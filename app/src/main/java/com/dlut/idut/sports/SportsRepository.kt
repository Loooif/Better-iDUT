package com.dlut.idut.sports

import com.dlut.idut.data.WhistleSession

import android.content.Context
import android.webkit.CookieManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalTime

data class CampusRunSnapshot(
    val isRunning: Boolean,
    val statusLabel: String,
    val period: String?,
    val distanceMeters: Int,
    val goalMeters: Int,
    val countdownSeconds: Int?,
    val timeText: String?,
    val updatedAt: Long,
    /** 记录已经结束且达到目标；UI 用绿色对勾表示。 */
    val isCompleted: Boolean = false,
    /** 记录结束但未达到目标时用于区分“未通过”。 */
    val success: Boolean? = null,
    /** 今天是否还有校园跑任务。早操/晚操块消失后为 false。 */
    val hasTask: Boolean = true,
    /** 教务/体育接口返回的本学期已完成次数；未返回时为 null。 */
    val completedCount: Int? = null,
    /** 本学期总次数目标，平台没有返回时默认 30。 */
    val targetCount: Int = 30,
    /**
     * 今天这一次是否已经完成打卡（跑到目标且合格）。
     * 每人每天只能打卡一次 —— 为 true 时不必再挂流体云。
     */
    val checkedInToday: Boolean = false,
    /**
     * 当前是否处于可打卡时段（平台下发了任务块）。
     * 不在时段内就没有必要提醒。
     */
    val inCheckInWindow: Boolean = false,
    /**
     * 单次打卡的总时限剩余（秒）。
     *
     * 校方规则：3 公里必须 50 分钟内跑完。
     * 平台不下发时限，但给了已跑时长（exercise_run_time_show），
     * 用它倒推起跑时刻算剩余，比「首次观测时刻」可靠得多。
     */
    val totalLimitLeftSeconds: Int? = null
)

class SportsSessionMissingException : Exception("需要登录体育平台")
/**
 * [strong] 为 true 表示平台明确说了 token 无效（abnormal: TIMEOUT / 401 / 403）；
 * 为 false 只是一次没拿到 JSON（例如 base 猜错回了 HTML），不能据此断定 token 过期。
 * [detail] 是给诊断面板看的原始原因（HTTP 码、abnormal 头、异常文本）。
 */
class SportsAuthExpiredException(
    val strong: Boolean = true,
    val detail: String = ""
) : Exception("体育平台登录已过期" + detail.suffix())
class SportsNetworkException(val detail: String = "") :
    Exception("体育平台暂时不可用" + detail.suffix())
class SportsServerException(val detail: String = "") :
    Exception("体育平台返回异常" + detail.suffix())

private fun String.suffix(): String = if (isBlank()) "" else "：$this"

/** 探活结果：只有真正拿到 findExeRule 的 PASS 才算 OK。 */
enum class SportsProbeState { OK, REJECTED, UNKNOWN }

data class SportsProbe(
    val state: SportsProbeState,
    val detail: String,
    val apiBase: String = "",
    val userId: String = ""
)

object SportsRepository {

    private const val RULE_PATH = "extExercise/findExeRule"
    private const val DETAIL_PATH = "extExercise/findExtExercise"
    /** 学期成绩列表：含健身长跑 / 体育社团 / 体育竞赛等次数（全部学期） */
    private const val RESULT_LIST_PATH = "crmTesult/selectResultList"
    /** 单次打卡总时限：50 分钟 */
    private const val TOTAL_LIMIT_SECONDS = 50 * 60
    private const val DEFAULT_GOAL_METERS = 3000
    private const val DEFAULT_TARGET_COUNT = 30

    /** 体育社团 / 体育竞赛各自最多能抵扣的次数 */
    private const val MAX_OFFSET_PER_TYPE = 10

    /** 提取数字用的正则，编译一次复用 */
    private val NUMBER_PATTERN = Regex("-?\\d+(?:\\.\\d+)?")

    /** 低于这个长度的 userId 大概率是碎片，排到最后试 */
    private const val MIN_PLAUSIBLE_ID_LEN = 4

    /** 深度扫描 JSON 的最大层数 */
    private const val MAX_SCAN_DEPTH = 4

    /** 一学期的次数不可能超过这个数，超了说明读错字段了 */
    private const val MAX_REASONABLE_COUNT = 100

    /** 距离字段的候选名 */
    private val DISTANCE_KEYS = arrayOf("distance", "run_distance", "runDistance", "already_distance")

    /** 目标距离字段的候选名 */
    private val GOAL_KEYS = arrayOf("require_distance", "requireDistance", "goal")

    // completion_progress 里的字段名（平台固定，改不了）
    private const val FIELD_TERM_REQUIRE = "term_require"
    private const val FIELD_TERM_DONE = "term_completion"
    private const val FIELD_AM_REQUIRE = "term_am_require"
    private const val FIELD_PM_REQUIRE = "term_pm_require"
    private const val FIELD_AM_DONE = "term_am_completion"
    private const val FIELD_PM_DONE = "term_pm_completion"

    private val TOTAL_COUNT_KEYS = listOf(
        "totalCount", "total_count", "totalNum", "total_num",
        "totalTimes", "total_times", "runTotal", "run_total",
        "requireCount", "require_count", "needCount", "need_count",
        "termCount", "term_count", "allCount", "all_count",
        "targetCount", "target_count", "total"
    )
    private val COMPLETED_COUNT_KEYS = listOf(
        "finishCount", "finish_count", "finishedCount", "finished_count",
        "completedCount", "completed_count", "successCount", "success_count",
        "doneCount", "done_count", "finishNum", "finish_num",
        "completeCount", "complete_count"
    )

    /** 校园跑的时段：中午 12 点前算早操，之后算晚操。 */
    fun currentPeriodLabel(): String =
        if (LocalTime.now().hour < 12) "早操" else "晚操"

    /** 最近一次取数/探活的真实原因，诊断面板直接读它。 */
    @Volatile
    var lastDiagnostic: String? = null
        private set

    private const val LOAD_TIMEOUT_MS = 30_000L
    private const val CONNECT_TIMEOUT_MS = 5_000
    private const val READ_TIMEOUT_MS = 8_000

    private val TITLE_PATTERN = Regex("<title[^>]*>(.*?)</title>", RegexOption.IGNORE_CASE)
    private val HTML_NOISE_PATTERNS = listOf(
        Regex("<script[\\s\\S]*?</script>", RegexOption.IGNORE_CASE),
        Regex("<style[\\s\\S]*?</style>", RegexOption.IGNORE_CASE)
    )
    private val BARE_TAG_PATTERN = Regex("<[^>]+>")
    private val WHITESPACE_PATTERN = Regex("\\s+")

    /** HTML 诊断摘要截取长度 */
    private const val HINT_PREVIEW_LEN = 60

    /** 必须伪装成官方 App 的 UA，平台会校验 weishao 标识 */
    private val USER_AGENT = "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36 weishao(3.3.12.75026)"
    private const val MAX_PROBES = 6
    private const val PROBE_GAP_MS = 400L

    suspend fun load(context: Context): CampusRunSnapshot = withContext(Dispatchers.IO) {
        val session = SportsSessionStore.get(context) ?: throw SportsSessionMissingException()
        val attempts = mutableListOf<String>()
        val snapshot = withTimeoutOrNull(LOAD_TIMEOUT_MS) {
            try {
                // 快路径：上次成功的 base + userId 直接打一次，正常情况一条请求就够。
                // 以前每轮轮询都跑 4×4 的矩阵，等于每半分钟往平台打十几发，
                // 平台很容易当成异常流量，abnormal=TIMEOUT / 302 多半就是这么来的。
                loadAt(session)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                attempts += "快路径(${shortBase(session.apiBase)})${reason(e)}"
                // 慢路径：确认失败才展开候选，最多 6 次，每次之间留 400ms 间隔。
                loadAttempts(context, session, attempts)
            }
        }
        if (snapshot != null) return@withContext snapshot
        val detail = attempts.takeLast(4).joinToString("；").ifBlank { "一次请求都没发出去" }
        lastDiagnostic = "整体超时 ${LOAD_TIMEOUT_MS / 1000}s｜$detail"
        throw SportsNetworkException("整体超时 ${LOAD_TIMEOUT_MS / 1000}s")
    }

    /**
     * 慢路径：base × userId 矩阵逐个试，最多 [MAX_PROBES] 次。
     *
     * 某个 base 明确拒绝 token 时，换 userId 也救不回来 —— 直接跳到下一个 base。
     */
    private suspend fun loadAttempts(
        context: Context,
        session: SportsSession,
        attempts: MutableList<String>
    ): CampusRunSnapshot {
        var lastError: Exception? = null
        var used = 0

        for (base in candidateBases(session.apiBase)) {
            for (uid in candidateUserIds(context, session.userId)) {
                if (used >= MAX_PROBES) {
                    lastDiagnostic = "全部失败｜" + attempts.takeLast(4).joinToString("；")
                    throw lastError ?: SportsServerException("没有可用的接口地址")
                }
                used++

                val probe = session.copy(apiBase = base, userId = uid)
                try {
                    val snapshot = loadAt(probe)
                    // 成功的组合写回去，下次一条请求就够
                    SportsSessionStore.save(context, session.token, uid, base)
                    lastDiagnostic = "成功 ${shortBase(base)}｜uid=${uid.ifBlank { "-" }}"
                    return snapshot
                } catch (e: Exception) {
                    lastError = e
                    attempts += "${shortBase(base)}｜${uid.ifBlank { "-" }}｜${reason(e)}"
                    if (e is SportsAuthExpiredException && e.strong) break
                    delay(PROBE_GAP_MS)
                }
            }
        }
        lastDiagnostic = "全部失败｜" + attempts.takeLast(4).joinToString("；")
        throw lastError ?: SportsServerException("没有可用的接口地址")
    }

    /** 把异常压成一句短原因，直接进诊断面板 */
    private fun reason(e: Exception): String {
        val (tag, fallback) = when (e) {
            is SportsAuthExpiredException ->
                "鉴权" to (if (e.strong) "被拒绝" else "非 JSON")
            is SportsNetworkException -> "网络" to "不可达"
            is SportsServerException -> "服务端" to "异常"
            else -> return e.javaClass.simpleName
        }
        val detail = (e as? SportsAuthExpiredException)?.detail
            ?: (e as? SportsNetworkException)?.detail
            ?: (e as? SportsServerException)?.detail
        return tag + "(" + (detail?.takeIf { it.isNotBlank() } ?: fallback) + ")"
    }

    /** 调试用的短标签：`vpn-mobilenew` 这种，日志里一眼能看出走的哪条路 */
    private fun shortBase(base: String): String {
        val viaVpn = base.startsWith(SportsPlatform.WEBVPN_ORIGIN)
        // 末尾带不带斜杠都要认，先去掉尾部再取最后一段
        val leaf = base.trimEnd('/').substringAfterLast('/')
        val route = when (leaf) {
            "mobilenew" -> "mobilenew"
            "mobile" -> "mobile"
            else -> "root"
        }
        return (if (viaVpn) "vpn" else "直连") + "-" + route
    }

    private suspend fun loadAt(session: SportsSession): CampusRunSnapshot {
        val cookie = cookieHeader(session)

        // ── 第一步：问规则，拿到今天有没有任务、任务 id ──
        val rule = post(session, RULE_PATH, mapOf("userId" to session.userId), cookie)
        if (rule.optString("status") != "PASS") throw SportsServerException()

        val isRun = isRunFlag(rule)
        val amId = taskId(rule, "amId")
        val pmId = taskId(rule, "pmId")
        val taskFlag = isRun || amId != null || pmId != null ||
            rule.optBoolean("hasRun", false) || rule.optBoolean("hasTask", false)

        // ── 第二步：有任务就拉详情 ──
        //
        // 跑完后平台会把 isRun 归 0，但 amId/pmId 仍指向刚结束的记录。
        // 所以判断条件不能只看 isRun，否则距离和合格状态全丢。
        // 详情拉不到不影响大局 —— rule 里的 amDel/pmDel 还能兜底。
        val detail = if (isRun || amId != null || pmId != null) {
            runCatching {
                post(
                    session,
                    DETAIL_PATH,
                    buildMap {
                        put("userId", session.userId)
                        amId?.let { put("amId", it) }
                        pmId?.let { put("pmId", it) }
                    },
                    cookie
                )
            }.getOrNull()?.takeIf { it.optString("status") == "PASS" }
        } else null

        val amDel = detail?.optJSONObject("amDel") ?: rule.optJSONObject("amDel")
        val pmDel = detail?.optJSONObject("pmDel") ?: rule.optJSONObject("pmDel")

        // ── 第三步：锁定要展示的那条记录 ──
        //
        // ⚠️ 记录必须按「当前时段」取，不能全局挑一条。
        //   时段标签是按下单时刻算的，若全局挑「已结束」的记录，
        //   就会出现「已结束·未通过 + 晚操」这种自相矛盾的组合
        //   （上午跑完的记录被贴到晚上，而晚操还没开始）。
        val liveRecord = pickActive(amDel, pmDel)?.takeIf {
            hasCountdown(it) && it.optInt("exercise_run_status", -1) != 2
        }
        val morning = LocalTime.now().hour < 12
        val active = liveRecord ?: (if (morning) amDel else pmDel)

        val activeStatus = active?.optInt("exercise_run_status", -1) ?: -1
        val countdown = active?.let { countdownOf(it) }

        // ── 第四步：判定「是否真的在跑」 ──
        //
        // 判据只有一个：平台下发了有效倒计时。
        // 没起跑、或上次残留 status=1 的记录，倒计时都是空/0，不能算在跑。
        val hasTask = when {
            active != null && (countdown != null || activeStatus != 1) -> true
            isRun || amId != null || pmId != null -> true
            else -> taskFlag
        }

        val isLive = countdown != null && activeStatus != 2

        // ── 第五步：距离与目标 ──
        // 只有正在跑或已结束的记录才有距离；其余一律按 0 处理。
        val recordDistance = if (isLive || activeStatus != 1) {
            firstNumber(active, *DISTANCE_KEYS)?.coerceAtLeast(0) ?: 0
        } else 0

        val goal = firstPositiveInt(active, *GOAL_KEYS)
            ?: firstPositiveInt(rule, *GOAL_KEYS)
            ?: DEFAULT_GOAL_METERS

        val success = readSuccess(active, activeStatus, recordDistance, goal)
        val completed = activeStatus == 2 && success != false

        // rule 顶层偶尔也带一个距离，详情里没有时用它补
        val fallbackDistance = if (isLive || activeStatus == 2) {
            if (recordDistance > 0) recordDistance
            else (firstNumber(rule, *DISTANCE_KEYS) ?: 0).coerceAtLeast(0)
        } else 0

        // 文案只用「未起跑 / 已起跑 / 已完成 / 今日无任务」四种。
        //   不再出现「已结束」「未通过」——用户看到负面词又没有可操作项，只会困惑。
        val label = when {
            isLive -> "已起跑"
            active == null -> if (hasTask) "未起跑" else "今日无任务"
            activeStatus == 2 && success == true -> "已完成"
            else -> "未起跑"
        }

        // 「已打卡」= 当前时段的记录跑到目标且合格
        //
        //   每人每天只能打卡一次，已打卡就没必要再挂流体云。
        val checkedInToday = completed && success == true

        // 「在打卡时段」= 平台下发了任务块（早操 amId / 晚操 pmId，或 isRun=1）
        //
        //   ★ 「未起跑」和「0 米」的区别就在这里：
        //      · 未起跑：平台没有任何这一场跑步的记录，没有计时、没有距离
        //      · 0 米   ：平台已经有记录和计时（操场机器检测到起跑），只是还没跑出距离
        //   判据：isLive 为 true 表示平台下发了倒计时（计时在走）
        val inWindow = hasTask && (isRun || amId != null || pmId != null ||
                isLive || activeStatus != 1)

        // 总时限剩余改由 Monitor / 页面本地计时负责（见 CampusRunSession）。
        //   ⚠️ 平台字段不可靠：
        //     · running_countdown_time 是「距下个打卡点」的倒计时，不是总时长
        //     · exercise_run_time_show 实测会随打卡点重置（过一次又从 20:00 起算）
        //   所以这里不推算，交给本地以「起跑时刻」为锚点计时。

        // 优先用「学期成绩汇总」算有效次数（健身长跑 + 社团/竞赛抵扣），
        // 拿不到再退回 completion_progress 的老逻辑。
        val semesterCounts = fetchSemesterCounts(session, cookie)
        val counts = semesterCounts ?: readCounts(rule, detail)
        val target = counts.first ?: DEFAULT_TARGET_COUNT
        val completedCount = counts.second?.coerceIn(0, target)

        return CampusRunSnapshot(
            isRunning = isLive,
            statusLabel = label,
            period = currentPeriodLabel(),
            // 已完成但没读到距离时，直接按目标值显示，避免出现「已完成 · 0 米」
            distanceMeters = if (completed && fallbackDistance <= 0) goal else fallbackDistance,
            goalMeters = goal,
            countdownSeconds = countdown,
            timeText = if (isLive || activeStatus != 1) {
                active?.optString("exercise_run_time_show")
                    ?.takeIf { it.isNotBlank() }
                    ?: active?.optString("time")?.takeIf { it.isNotBlank() }
            } else {
                null
            },
            updatedAt = System.currentTimeMillis(),
            isCompleted = completed,
            success = success,
            hasTask = hasTask,
            completedCount = completedCount,
            targetCount = target,
            checkedInToday = checkedInToday,
            inCheckInWindow = inWindow
        )
    }

    /**
     * 候选接口根路径。
     *
     * ⚠️ `/mobilenew/` 里也含 `/mobile`，所以判断顺序不能反 ——
     * 先判更长的那段，否则根路径会被截成 `/mobilenew/`，永远试不到真正的根。
     */
    private fun candidateBases(apiBase: String): List<String> {
        val base = apiBase.trimEnd('/') + "/"
        val root = when {
            base.contains("/mobilenew/") -> base.substringBefore("/mobilenew/")
            base.contains("/mobile/") -> base.substringBefore("/mobile/")
            else -> base.removeSuffix("/")
        }.trimEnd('/') + "/"

        return listOf(base, root, root + "mobile/", root + "mobilenew/").distinct()
    }

    /**
     * 平台真实 userId 可能是站内数字 id，也可能直接使用学号；页面只给 token 时
     * 不能只押一个值。依次尝试已知候选，成功后再回写。
     */
    /**
     * 登录页抓到 token 后先问平台一次它能不能用。
     * 平台 localStorage 里可能残留上一次的旧 token，平台自己还没刷新时我们抢先抓走，
     * 原生请求就会报「登录已过期」。返回 true = 可用，false = 平台明确拒绝，null = 没问出结果。
     */
    suspend fun probe(
        context: Context,
        token: String,
        userId: String,
        apiBase: String
    ): SportsProbe = withContext(Dispatchers.IO) {
        val session = SportsSession(token, userId, apiBase)
        val userIds = candidateUserIds(context, userId)
        var rejected = false
        val traces = mutableListOf<String>()

        outer@ for (base in candidateBases(apiBase)) {
            for (uid in userIds) {
                val attempt = session.copy(apiBase = base, userId = uid)
                val tag = shortBase(base) + "｜" + uid.ifBlank { "-" }

                try {
                    val json = post(attempt, RULE_PATH, mapOf("userId" to uid), cookieHeader(attempt))
                    val status = json.optString("status")

                    if (status == "PASS") {
                        val desc = "findExeRule 正常｜$tag"
                        lastDiagnostic = desc
                        return@withContext SportsProbe(SportsProbeState.OK, desc, base, uid)
                    }
                    // 通了但业务没通过 —— 这不叫「已连接」，继续换候选
                    traces += "$tag｜status=$status"
                } catch (e: SportsAuthExpiredException) {
                    if (e.strong) rejected = true
                    traces += "$tag｜" + reason(e)
                    // 明确拒绝，换 uid 无意义，直接跳到下一个 base
                    if (e.strong) continue@outer
                } catch (e: Exception) {
                    traces += "$tag｜" + reason(e)
                }
            }
        }

        val summary = traces.takeLast(3).joinToString("；").ifBlank { "没有发出请求" }
        lastDiagnostic = "探活失败｜$summary"
        SportsProbe(
            state = if (rejected) SportsProbeState.REJECTED else SportsProbeState.UNKNOWN,
            detail = summary
        )
    }

    /**
     * userId 候选列表。
     *
     * 页面抓到的 token 有时配的是一个碎片 id（比如 `1`），
     * 所以长值（学号 / 站内 id）排前面，短值垫底，空串永远最后兜底。
     */
    private fun candidateUserIds(context: Context, saved: String): List<String> {
        val raw = sequenceOf(
            saved,
            WhistleSession.studentNumber(context).orEmpty(),
            WhistleSession.userId(context).orEmpty()
        ).map(String::trim).filter(String::isNotEmpty).distinct().toList()

        val (long, short) = raw.partition { it.length >= MIN_PLAUSIBLE_ID_LEN }
        return (long + short + "").distinct()
    }

    /**
     * 从早操 / 晚操两条记录里挑出「该关注的那一条」。
     *
     * 优先级：
     *   1. 有有效倒计时 → 正在跑，取跑得最远的
     *   2. 都没有倒计时 → 按状态排：已结束(2) > 未起跑(0) > 进行中残留(1)
     */
    private fun pickActive(amDel: JSONObject?, pmDel: JSONObject?): JSONObject? {
        val all = listOfNotNull(amDel, pmDel)
        if (all.isEmpty()) return null

        val running = all.filter { hasCountdown(it) }
        when {
            running.size > 1 -> {
                // 两条都在跑（极少见），取距离更远的那条
                return running.maxByOrNull { (firstNumber(it, "distance") ?: 0) * 1000L + (countdownOf(it) ?: 0) }
            }
            running.size == 1 -> return running.first()
        }

        return all.maxByOrNull { score(it) }
    }

    /**
     * 判定这一场是否合格。
     *
     * 优先信平台给的 `issuccess`（0/1）；没给就自己算：
     * 已结束(status=2) 且距离达到目标即为合格，其余情况返回 null 表示未知。
     */
    private fun readSuccess(
        active: JSONObject?,
        status: Int,
        distance: Int,
        goal: Int
    ): Boolean? {
        val flag = active?.optInt("issuccess", -1) ?: -1
        if (flag >= 0) return flag != 0
        if (status == 2) return distance >= goal
        return null
    }

    /** isRun 字段可能是 "1" 字符串也可能是 true 布尔，两种都认 */
    private fun isRunFlag(rule: JSONObject): Boolean =
        rule.optString("isRun", "0") == "1" || rule.optBoolean("isRun", false)

    /** 读任务 id，空串和字面量 "null" 都当作没有 */
    private fun taskId(rule: JSONObject, key: String): String? =
        rule.optString(key).takeIf { it.isNotBlank() && it != "null" }

    private fun hasCountdown(rec: JSONObject): Boolean = countdownOf(rec) != null

    private fun countdownOf(rec: JSONObject): Int? = firstPositiveDuration(
        rec, "running_countdown_time", "countdown", "countdown_time"
    )

    /** 排序分值：状态权重 + 合格加分 + 距离 */
    private fun score(rec: JSONObject): Long {
        val statusWeight = when (rec.optInt("exercise_run_status", -1)) {
            2 -> 30
            0 -> 20
            1 -> 10
            else -> 0
        }
        val successBonus = rec.optInt("issuccess", 0) * 5
        val distance = firstNumber(rec, "distance") ?: 0
        return (statusWeight + successBonus).toLong() * 1_000_000L + distance
    }

    /** "01:23:45" / "23:45" / "45" → 秒 */
    private fun parseDurationSeconds(raw: String?): Int? {
        val t = raw?.trim().takeIf { !it.isNullOrBlank() } ?: return null
        val parts = t.split(':').mapNotNull { it.toIntOrNull() }
        if (parts.isEmpty()) return null
        return when (parts.size) {
            3 -> parts[0] * 3600 + parts[1] * 60 + parts[2]
            2 -> parts[0] * 60 + parts[1]
            else -> parts[0]
        }
    }

    /** 按给定顺序找第一个能解析成数字的字段 */
    private fun firstNumber(json: JSONObject?, vararg keys: String): Int? {
        if (json == null) return null
        return keys.asSequence()
            .filter { json.has(it) }
            .mapNotNull { key ->
                when (val raw = json.opt(key)) {
                    is Number -> raw.toInt()
                    is String -> number(raw)
                    else -> null
                }
            }
            .firstOrNull()
    }

    private fun firstPositiveInt(json: JSONObject?, vararg keys: String): Int? =
        firstNumber(json, *keys)?.takeIf { it > 0 }

    /**
     * 倒计时可能是秒数（600），也可能是 HH:mm:ss / mm:ss。
     * 只有大于 0 才代表当前真的在跑；没有这个字段就按未起跑处理。
     */
    /**
     * 倒计时取值：可能是秒数，也可能是 `HH:mm:ss`。
     * 只有 > 0 才算「真的在跑」，缺字段一律按未起跑处理。
     */
    private fun firstPositiveDuration(json: JSONObject?, vararg keys: String): Int? {
        if (json == null) return null
        for (key in keys) {
            if (!json.has(key)) continue
            val secs = when (val raw = json.opt(key)) {
                is Number -> raw.toInt()
                is String -> parseDuration(raw)
                else -> null
            } ?: continue
            if (secs > 0) return secs
        }
        return null
    }

    /** `mm:ss` / `HH:mm:ss` / 纯秒数 → 秒 */
    private fun parseDuration(raw: String): Int? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        if (!text.contains(':')) return number(text)

        val segs = text.split(':').mapNotNull { it.toIntOrNull() }
        return when (segs.size) {
            2 -> segs[0] * 60 + segs[1]
            3 -> segs[0] * 3600 + segs[1] * 60 + segs[2]
            else -> null
        }
    }

    /**
     * 官方前端实际读取的是：
     *   extExercise.completion_progress.term_completion
     *   extExercise.completion_progress.term_require
     * 旧实现只扫描 rule 顶层，所以这两个字段一直读不到，页面只能显示“共 30 次”。
     * 这里优先按官方结构取，找不到再退回旧的候选字段解析。
     */
    /**
     * 读本学期有效次数。
     *
     * 平台接口 `mobile/crmTesult/selectResultDetail` 返回：
     *   enduranceNum  健身长跑次数（自己跑的）
     *   communityNum  体育社团次数
     *   oncampusNum   体育竞赛次数
     *
     * 校规则：社团和竞赛各自最多抵 [MAX_OFFSET_PER_TYPE] 次，
     * 有效次数 = 长跑 + min(社团, 10) + min(竞赛, 10)。
     *
     * @return (目标, 已完成有效次数)；拿不到返回 null 交给老逻辑
     */
    /** 学期成绩缓存：避免每 5 秒轮询都打一次 selectResultList（平台会限流） */
    @Volatile
    private var semesterCacheAt = 0L
    @Volatile
    private var semesterCache: Pair<Int, Int>? = null
    private const val SEMESTER_CACHE_MS = 60_000L

    private fun fetchSemesterCounts(session: SportsSession, cookie: String): Pair<Int, Int>? {
        val now = System.currentTimeMillis()
        if (semesterCache != null && now - semesterCacheAt < SEMESTER_CACHE_MS) {
            return semesterCache
        }
        val json = runCatching {
            post(
                session,
                RESULT_LIST_PATH,
                mapOf("userId" to session.userId),
                cookie
            )
        }.getOrNull()?.takeIf { it.optString("status") == "PASS" } ?: return null

        // dataList 按学期倒序，第一个就是本学期
        val list = json.optJSONArray("dataList") ?: return null
        val current = list.optJSONObject(0) ?: return null

        val endurance = current.optString("enduranceNum").toIntOrNull() ?: return null
        val community = current.optString("communityNum").toIntOrNull() ?: 0
        val oncampus = current.optString("oncampusNum").toIntOrNull() ?: 0

        // 社团 / 竞赛分别上限 10 次
        val effective = endurance +
            community.coerceIn(0, MAX_OFFSET_PER_TYPE) +
            oncampus.coerceIn(0, MAX_OFFSET_PER_TYPE)

        val result = DEFAULT_TARGET_COUNT to effective
        semesterCache = result
        semesterCacheAt = System.currentTimeMillis()
        return result
    }

    /**
     * 读「已完成 / 总目标」次数。
     *
     * 优先走官方结构 `completion_progress`：
     *   - 有 `term_require` 用它和 `term_completion`
     *   - 否则把早晚操的要求次数相加（`term_am_require + term_pm_require`）
     *   - 只有完成数没有要求数时，目标留空让上层兜底
     *
     * 官方结构找不到才退回一堆候选字段名逐个试，最后再深扫一遍。
     */
    private fun readCounts(rule: JSONObject, detail: JSONObject?): Pair<Int?, Int?> {
        readOfficialCounts(rule)?.let { return it }
        detail?.let { readOfficialCounts(it) }?.let { return it }

        val sources = listOfNotNull(rule, detail)

        val goal = sources
            .firstNotNullOfOrNull { firstPositiveInt(it, *TOTAL_COUNT_KEYS.toTypedArray()) }
            ?.takeIf { it in 1..MAX_REASONABLE_COUNT }

        val done = sources
            .firstNotNullOfOrNull { firstNumber(it, *COMPLETED_COUNT_KEYS.toTypedArray()) }
            ?.takeIf { it >= 0 }

        return if (done != null) {
            goal to done
        } else {
            goal to deepNumberByKeys(sources, COMPLETED_COUNT_KEYS)
        }
    }

    /**
     * 从官方 `completion_progress` 结构读次数。
     * 返回 null 表示这个 JSON 里没有该结构，交给候选字段兜底。
     */
    private fun readOfficialCounts(json: JSONObject): Pair<Int?, Int?>? {
        val p = findCompletionProgress(json) ?: return null
        val completed = p.optInt(FIELD_TERM_DONE, -1)
            .takeIf { it >= 0 }

        // ① 整体要求次数
        val totalRequire = p.optInt(FIELD_TERM_REQUIRE, -1)
        if (totalRequire > 0) return totalRequire to completed

        // ② 早操 + 晚操分别要求
        val amReq = p.optInt(FIELD_AM_REQUIRE, 0)
        val pmReq = p.optInt(FIELD_PM_REQUIRE, 0)
        val splitRequire = amReq + pmReq
        if (splitRequire > 0) {
            val splitDone = p.optInt(FIELD_AM_DONE, 0) + p.optInt(FIELD_PM_DONE, 0)
            return splitRequire to splitDone.takeIf { it >= 0 }
        }

        // ③ 只有完成次数
        if (completed != null) return null to completed
        return null
    }

    /**
     * 找到 `completion_progress` 对象。
     *
     * 平台在不同版本里把它放在四个位置之一，逐个探测：
     * 顶层 / extExercise 下 / data.extExercise 下 / result.extExercise 下。
     */
    private fun findCompletionProgress(root: JSONObject?): JSONObject? {
        if (root == null) return null
        val paths = listOf(
            listOf<String>(),
            listOf("extExercise"),
            listOf("data", "extExercise"),
            listOf("result", "extExercise")
        )
        for (path in paths) {
            var node: JSONObject = root
            for (step in path) {
                node = node.optJSONObject(step) ?: break
            }
            node.optJSONObject("completion_progress")?.let { return it }
        }
        return null
    }

    /**
     * 深度优先找第一个命中的数字字段，最多下钻 [MAX_SCAN_DEPTH] 层。
     *
     * 兜底用 —— 平台结构不稳定时，宁可多翻几层也不想漏掉。
     * 用显式栈代替递归，避免结构异常深时爆栈。
     */
    private fun deepNumberByKeys(roots: List<JSONObject>, keys: List<String>): Int? {
        val wanted = keys.toTypedArray()
        for (root in roots) {
            val stack = ArrayDeque<Pair<JSONObject, Int>>()
            stack.addLast(root to 0)
            while (stack.isNotEmpty()) {
                val (node, depth) = stack.removeLast()
                firstNumber(node, *wanted)?.let { return it }
                if (depth >= MAX_SCAN_DEPTH) continue
                val it = node.keys()
                while (it.hasNext()) {
                    (node.opt(it.next()) as? JSONObject)?.let { child ->
                        stack.addLast(child to depth + 1)
                    }
                }
            }
        }
        return null
    }

    /**
     * 拼 Cookie 请求头。
     *
     * 必须回到主线程读 —— CookieManager 内部绑定 WebView 线程，
     * 在 IO 线程调会抛异常或读到空串。走 WebVPN 时网关和平台是
     * 两个域，两边的 Cookie 都得带上。
     */
    private suspend fun cookieHeader(session: SportsSession): String =
        withContext(Dispatchers.Main.immediate) {
            val cm = CookieManager.getInstance()
            val forTarget = cm.getCookie(session.apiBase).orEmpty()
            val forGateway = if (session.apiBase.startsWith(SportsPlatform.WEBVPN_ORIGIN)) {
                cm.getCookie(SportsPlatform.WEBVPN_ORIGIN + "/").orEmpty()
            } else {
                ""
            }
            sequenceOf(forTarget, forGateway)
                .filter(String::isNotBlank)
                .distinct()
                .joinToString("; ")
        }

    /**
     * 向平台发一次签名请求，返回解析后的 JSON。
     *
     * 错误分类（上层靠它决定「换 base 重试」还是「该重登了」）：
     *   - [SportsAuthExpiredException] strong=true → 平台明确说 token 不行
     *   - [SportsAuthExpiredException] strong=false → 回了 HTML，多半是 base 猜错
     *   - [SportsNetworkException] → 网络层问题
     *   - [SportsServerException] → 通了但业务异常
     */
    private fun post(
        session: SportsSession,
        path: String,
        params: Map<String, String?>,
        cookie: String
    ): JSONObject {
        val body = buildPayload(params)

        val conn = try {
            URL(session.apiBase + path).openConnection() as HttpURLConnection
        } catch (e: Exception) {
            throw SportsNetworkException("地址非法 ${session.apiBase}$path")
        }

        try {
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.connectTimeout = CONNECT_TIMEOUT_MS
            conn.readTimeout = READ_TIMEOUT_MS
            conn.instanceFollowRedirects = false
            conn.useCaches = false
            applyHeaders(conn, session, cookie)

            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }

            // 平台有时不返 4xx，而是塞一个 abnormal 头说明会话已废
            if (conn.getHeaderField("abnormal") == "TIMEOUT") {
                throw SportsAuthExpiredException(true, "abnormal=TIMEOUT")
            }

            val code = conn.responseCode
            when {
                code in 300..399 || code == 401 || code == 403 ->
                    throw SportsAuthExpiredException(true, "HTTP $code")
                code !in 200..299 -> throw SportsServerException("HTTP $code")
            }

            val raw = conn.inputStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                ?: throw SportsServerException("无响应体")

            if (raw.trimStart().startsWith("<")) {
                // 可能是网关登录页，也可能是平台的 404 兜底页 —— 都不是我们想要的
                throw SportsAuthExpiredException(strong = false, detail = "返回 HTML：" + htmlHint(raw))
            }

            return try {
                JSONObject(raw)
            } catch (e: Exception) {
                throw SportsServerException("非 JSON 响应")
            }
        } catch (e: SportsAuthExpiredException) {
            throw e
        } catch (e: SportsServerException) {
            throw e
        } catch (e: IOException) {
            throw SportsNetworkException(e.message ?: e.javaClass.simpleName)
        } finally {
            runCatching { conn.disconnect() }
        }
    }

    /** 组装请求体：空值不上送，sign 用原始参数算（含空值判定在 sign 内部） */
    private fun buildPayload(params: Map<String, String?>): String {
        val json = JSONObject()
        params.filterValues { !it.isNullOrBlank() }
            .forEach { (k, v) -> json.put(k, v) }
        json.put("sign", SportsPlatform.sign(params))
        return json.toString()
    }

    /** 统一设置请求头 */
    private fun applyHeaders(conn: HttpURLConnection, session: SportsSession, cookie: String) {
        // Authorization 用平台原值（可能带 Bearer），其余 token 头用裸值，
        // 否则会出现 "Bearer Bearer" 这种被拒绝的组合
        val bare = session.token.trim().removePrefix("Bearer ").trim()

        conn.setRequestProperty("Content-Type", "application/json;charset=UTF-8")
        conn.setRequestProperty("Accept", "application/json, text/plain, */*")
        conn.setRequestProperty("User-Agent", USER_AGENT)
        conn.setRequestProperty("X-Requested-With", "XMLHttpRequest")
        conn.setRequestProperty("Authorization", session.token.trim())
        conn.setRequestProperty("tokenMobile", bare)
        conn.setRequestProperty("token", bare)
        conn.setRequestProperty("Origin", session.apiBase.trimEnd('/'))
        conn.setRequestProperty("Referer", session.apiBase)
        if (cookie.isNotBlank()) conn.setRequestProperty("Cookie", cookie)
    }

    /** 从 HTML 里抠出标题和开头几十个字，够判断这是登录页还是 404 兜底页。 */
    /** 从 HTML 里抠标题和前 60 个字，够判断这是登录页还是 404 兜底页 */
    private fun htmlHint(html: String): String {
        val title = TITLE_PATTERN.find(html)?.groupValues?.getOrNull(1)?.trim().orEmpty()

        var body = html
        for (pattern in HTML_NOISE_PATTERNS) {
            body = pattern.replace(body, " ")
        }
        body = BARE_TAG_PATTERN.replace(body, " ")
            .replace(WHITESPACE_PATTERN, " ")
            .trim()

        val preview = (if (title.isNotEmpty()) "标题=$title " else "") + body.take(HINT_PREVIEW_LEN)
        return preview.trim().ifBlank { "无内容" }
    }

    /** 从字符串里抠第一个数字（可带小数），取整返回 */
    private fun number(value: String?): Int? {
        val hit = NUMBER_PATTERN.find(value ?: return null) ?: return null
        return hit.value.toDoubleOrNull()?.toInt()
    }
}
