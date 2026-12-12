package com.dlut.idut.ui

import android.webkit.JavascriptInterface
import android.webkit.WebView

/**
 * 微哨容器原生桥
 *
 * 【为什么必须有这个】
 *   玉兰卡 H5（card.m.dlut.edu.cn）启动时会检查 `window.Whistle` 和
 *   `window.__nativeWhistleProxy` 是否存在。这两个对象**只能由原生层通过
 *   `WebView.addJavascriptInterface()` 注入**，用 JS 伪造的普通对象会被
 *   whistle.js 的 `configApp` 握手识破，于是页面直接跳到 errorPage。
 *
 *   这是之前一直进不去玉兰卡的根本原因。
 *
 * 【协议】
 *   页面调用   __nativeWhistleProxy.issueCommand(commandId, apiName, paramsJson)
 *   原生回调   window.Whistle.__onCommandCallback(commandId, resultJson)
 */
class WhistleBridge(private val webView: WebView) {

    /** 支持的 API 列表（页面会先 checkJsApi 探测） */
    private val supportedApis = setOf(
        "scanQRCode",
        "checkJsApi",
        "notifyUser",
        "httpRequestData",
        "startNativePage",
        "getVersion",
        "getNetworkType",
        "getDeviceId",
        "setOrientation",
        "closeWindow",
        "configApp"
    )

    @JavascriptInterface
    fun issueCommand(commandId: String?, apiName: String?, paras: String?) {
        if (commandId.isNullOrBlank() || apiName.isNullOrBlank()) return

        val params = runCatching {
            org.json.JSONObject(paras.orEmpty().ifBlank { "{}" })
        }.getOrDefault(org.json.JSONObject())

        val result: org.json.JSONObject = when (apiName) {

            "getVersion" -> org.json.JSONObject()
                // 官方字段名就是 whistle_version
                .put("whistle_version", CONTAINER_VERSION)
                .put("version", CONTAINER_VERSION)

            "configApp" -> org.json.JSONObject()

            "checkJsApi" -> {
                val r = org.json.JSONObject()
                val list = params.optJSONArray("jsApiList")
                val names = mutableListOf<String>()
                if (list != null) {
                    for (i in 0 until list.length()) names.add(list.optString(i))
                } else {
                    params.optString("jsApiList").split(',')
                        .map { it.trim() }.filter { it.isNotBlank() }
                        .forEach { names.add(it) }
                }
                names.forEach { r.put(it, it in supportedApis) }
                org.json.JSONObject().put("checkResult", r)
            }

            "getNetworkType" -> org.json.JSONObject().put("networkType", "wifi")

            "getDeviceId" -> org.json.JSONObject().put("deviceId", "android")

            "notifyUser" -> org.json.JSONObject()

            "setOrientation" -> {
                // 页面可以主动申请横竖屏（Egret 3D 场景会调这个）
                val to = params.optInt("toOrientation", 0)
                webView.post {
                    val act = webView.context as? android.app.Activity
                    act?.requestedOrientation = when (to) {
                        1 -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                        2 -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                        3 -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE
                        4 -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR
                        else -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                    }
                }
                org.json.JSONObject()
            }

            "closeWindow" -> org.json.JSONObject()

            "scanQRCode" -> org.json.JSONObject()
                .put("errMsg", "scanQRCode:cancel")
                .put("type", "raw")
                .put("result", "")

            "startNativePage" -> org.json.JSONObject()
                .put("errMsg", "startNativePage:fail unsupported")

            else -> org.json.JSONObject()
                .put("errMsg", "$apiName:fail unsupported")
        }

        callback(commandId, result)
    }

    /** 把结果回传给页面 */
    private fun callback(commandId: String, result: org.json.JSONObject) {
        val js = """
            (function(){
              try {
                if (window.Whistle && window.Whistle.__onCommandCallback) {
                  window.Whistle.__onCommandCallback(
                    ${org.json.JSONObject.quote(commandId)},
                    ${org.json.JSONObject.quote(result.toString())}
                  );
                }
              } catch(e) {}
            })();
        """.trimIndent()

        webView.post { webView.evaluateJavascript(js, null) }
    }

    companion object {
        const val CONTAINER_VERSION = "3.3.12.75026"
    }
}
