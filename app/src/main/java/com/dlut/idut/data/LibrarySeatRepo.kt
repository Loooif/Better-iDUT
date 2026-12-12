package com.dlut.idut.data

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * 图书馆座位预约状态
 *
 * 【为什么有用】
 *   图书馆规则：
 *     · 预约后 1 小时内必须到馆签到，否则自动取消
 *     · 暂离后 2 小时内必须返馆签到，否则座位被释放
 *   错过时限会被记违规，累计多次禁约。所以状态提醒很有价值。
 *
 * 【接口】（逆向自 smart.lib 的 main.min.js）
 *   GET https://smart.lib.dlut.edu.cn/Seatresv/GetMyOrder.asp?userid=&number=
 *   返回 { seatorder: [ { ... signinendtime / templeaveendtime ... } ] }
 *
 * 【userid 从哪来】
 *   页面里的 Egret 全局对象持有：
 *     DataManager.Shared().userid
 *          未登录 = "-1"
 *   所以需要先让 WebView 打开图书馆页面并登录，再从 JS 里读出来，
 *   缓存到本地，之后就能用纯 HTTP 轮询，不必每次开 WebView。
 */
object LibrarySeatRepo {

    private const val TAG = "IDUT_SEAT"
    private const val BASE = "https://smart.lib.dlut.edu.cn/"

    /** 一条预约记录 */
    data class SeatOrder(
        val roomName: String,        // 空间名称（阅览室）
        val seatNo: String,          // 座位号
        val status: String,          // 预约状态
        val reserveTime: String,     // 预约时间段
        /** 需要现在签到（预约后 1 小时内） */
        val needSignIn: Boolean,
        /** 签到截止时间（超时会被取消） */
        val signInDeadline: String?,
        /** 需要现在返馆（暂离后 2 小时内） */
        val needComeBack: Boolean,
        /** 暂离截止时间（超时座位释放） */
        val comeBackDeadline: String?,
        /** 需要签退 */
        val needSignOut: Boolean,
        /**
         * 状态起算时刻（平台下发的 validtime）。
         *
         * 进度条必须从这里算，不能用「截止时间 - 固定窗口」反推：
         * 平台下发的 validtime 才是真起点，反推会和真实秒数错位。
         */
        val startTime: String? = null
    )

    /** 诊断输出目录（由 Service 设置；为空则不写） */
    @Volatile
    var diagSink: java.io.File? = null

    /** 读取结果 */
    sealed class Result {
        data class Ok(val orders: List<SeatOrder>) : Result()
        data class NeedUserId(val message: String) : Result()
        data class Error(val message: String) : Result()
    }

    /**
     * 拉取我的预约
     *
     * @param userId 从页面 JS 缓存下来的 userid（"-1" 表示未登录）
     */
    suspend fun fetch(userId: String): Result = withContext(Dispatchers.IO) {
        if (userId.isBlank() || userId == "-1") {
            return@withContext Result.NeedUserId("需要先在图书馆页面登录")
        }

        val url = "${BASE}Seatresv/GetMyOrder/" +
                "?libid=dlut&userid=$userId&number=${Math.random()}"

        val body = try {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15000
                readTimeout = 20000
                requestMethod = "GET"
                setRequestProperty(
                    "User-Agent",
                    "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 " +
                            "(KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
                )
                setRequestProperty("Accept", "application/json, */*")
                setRequestProperty("Referer", BASE)
                // 带上 Cookie（会话由 WebView 建立）
                android.webkit.CookieManager.getInstance().getCookie(BASE)
                    ?.takeIf { it.isNotBlank() }
                    ?.let { setRequestProperty("Cookie", it) }
            }
            val code = conn.responseCode
            // ★ 服务端返回 GBK 编码，必须按 GBK 解码，否则中文乱码
            val rawBytes = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.use { it.readBytes() } ?: ByteArray(0)
            val text = String(rawBytes, charset("GBK"))
            conn.disconnect()
            if (code !in 200..299) {
                Log.w(TAG, "HTTP $code")
                return@withContext Result.Error("接口返回 $code")
            }
            text
        } catch (e: Exception) {
            Log.e(TAG, "请求失败: ${e.message}")
            return@withContext Result.Error("网络请求失败：${e.message.orEmpty().take(40)}")
        }

        Log.i(TAG, "原始返回(${body.length}B): ${body.take(400)}")

        runCatching { parse(body) }
            .getOrElse {
                Log.w(TAG, "解析失败: ${body.take(200)}")
                Result.Error("解析失败")
            }
    }

    private fun parse(body: String): Result {
        val json = runCatching { JSONObject(body) }.getOrNull()
        val code = json?.optInt("result", -999)
        // result=0 且 msg=invalid session 表示会话失效
        if (code == 0 && json?.optString("msg").orEmpty().contains("session", true)) {
            return Result.NeedUserId("登录会话已失效")
        }

        val arr = json?.optJSONArray("seatorder")
            ?: return Result.Ok(emptyList())

        val list = mutableListOf<SeatOrder>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val needSignIn = o.optBoolean("needsignin", false)
            val needComeBack = o.optBoolean("needcomeback", false)
            val needSignOut = o.optBoolean("needsignout", false)
            val needTempLeave = o.optBoolean("needtempleave", false)
            val state = o.optString("resvstate")

            // 只保留「正在进行」的记录
            //
            // 排除规则（这些是终态，不需要提醒）：
            //   已取消 / 已结束 / 已签退 / 违规 / 已过期
            //
            // 保留规则：有任一待办动作（签到/返馆/签退），
            //   或者状态明确是在馆/暂离/待签到
            val dead = state.contains("取消") || state.contains("结束") ||
                    state.contains("签退") || state.contains("违规") ||
                    state.contains("过期") || state.contains("失效")

            val active = !dead && (
                    needSignIn || needComeBack || needSignOut || needTempLeave ||
                            state.contains("待签到") || state.contains("在馆") ||
                            state.contains("暂离") || state.contains("使用中")
                    )

            if (!active) continue

            // 诊断：只保留「当前有效」的记录，便于核对真实字段
            runCatching {
                diagSink?.let { dir ->
                    java.io.File(dir, "seat_active.json").writeText(o.toString(2))
                }
            }

            list.add(
                SeatOrder(
                    roomName = o.optString("seatinfo"),
                    seatNo = "",
                    status = state,
                    reserveTime = o.optString("resvtime"),
                    needSignIn = needSignIn,
                    signInDeadline = o.optString("signinendtime")
                        .takeIf { it.isNotBlank() && it != "null" },
                    needComeBack = needComeBack,
                    comeBackDeadline = o.optString("templeaveendtime")
                        .takeIf { it.isNotBlank() && it != "null" },
                    needSignOut = needSignOut,
                    startTime = o.optString("validtime")
                        .takeIf { it.isNotBlank() && it != "null" }
                )
            )
        }
        Log.i(TAG, "有效预约 ${list.size} 条（总 ${arr.length()}）")
        list.forEach {
            Log.i(
                TAG,
                "  ${it.roomName} 状态=${it.status} 签到=${it.needSignIn}(${it.signInDeadline}) " +
                        "返馆=${it.needComeBack}(${it.comeBackDeadline})"
            )
        }
        return Result.Ok(list)
    }

}
