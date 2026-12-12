package com.dlut.idut.data

import org.json.JSONObject

/**
 * i大工 H5 首页数据提取器
 *
 * 原理：i大工 的 H5 页面把数据直接渲染进了 DOM（不是图片、不是加密），
 * 所以可以注入 JS 把文本读出来。
 *
 * 已确认的真实 DOM 结构（2026-11 抓取）：
 *   <font id="cardBalance">145.00</font>        一卡通余额
 *   <font id="networkfee">0</font>              网费余额
 *   #course_view_div                            课表区域
 *   #my_mail / #email                           邮箱
 */
object H5Extractor {

    /**
     * 提取首页所有数据。
     * 返回 JSON：{cardBalance, netBalance, courses:[{name,time,location,day}]}
     */
    val JS_EXTRACT_HOME = """
    (function() {
      function txt(sel) {
        var el = document.querySelector(sel);
        if (!el) return '';
        return (el.innerText || el.textContent || '').replace(/\s+/g, ' ').trim();
      }

      var out = {};

      // 一卡通余额
      out.cardBalance = txt('#cardBalance');

      // 网费余额
      out.netBalance = txt('#networkfee');

      // 邮箱未读数
      var mailEl = document.querySelector('#my_mail, #email');
      if (mailEl) {
        var m = (mailEl.innerText || '').match(/(\d+)\s*封/);
        out.mailCount = m ? m[1] : '';
      }

      // 课表：找 course_view_div 或 my_schedule_div
      var courseRoot = document.querySelector('#course_view_div')
                    || document.querySelector('#my_schedule_div')
                    || document.querySelector('#schedule_container');
      out.courses = [];
      if (courseRoot) {
        // 每节课通常是一个带课程名的块
        var items = courseRoot.querySelectorAll(
          '.course-item, .course-cell, li, [class*="course"]'
        );
        var seen = {};
        for (var i = 0; i < items.length; i++) {
          var t = (items[i].innerText || '').replace(/\s+/g, ' ').trim();
          if (!t || t.length < 2 || t.length > 120) continue;
          if (seen[t]) continue;
          seen[t] = 1;
          out.courses.push(t);
        }
        // 兜底：直接取整块的文本
        if (!out.courses.length) {
          var whole = (courseRoot.innerText || '').replace(/\s+/g, ' ').trim();
          if (whole) out.rawCourseText = whole;
        }
      }

      return JSON.stringify(out);
    })();
    """.trimIndent()

    data class HomeData(
        val cardBalance: String?,
        val netBalance: String?,
        val mailCount: String?,
        val courseTexts: List<String>,
        val rawCourseText: String?
    )

    fun parse(json: String): HomeData? {
        val cleaned = json.trim()
            .removeSurrounding("\"")
            .replace("\\\"", "\"")
            .replace("\\\\", "\\")
            .replace("\\/", "/")

        if (cleaned.isBlank() || cleaned == "null") return null

        return runCatching {
            val o = JSONObject(cleaned)
            val courses = mutableListOf<String>()
            o.optJSONArray("courses")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val s = arr.optString(i)
                    if (s.isNotBlank()) courses.add(s)
                }
            }
            HomeData(
                cardBalance = o.optString("cardBalance").takeIf { it.isNotBlank() && it != "0" },
                netBalance = o.optString("netBalance").takeIf { it.isNotBlank() },
                mailCount = o.optString("mailCount").takeIf { it.isNotBlank() },
                courseTexts = courses,
                rawCourseText = o.optString("rawCourseText").takeIf { it.isNotBlank() }
            )
        }.getOrNull()
    }
}
