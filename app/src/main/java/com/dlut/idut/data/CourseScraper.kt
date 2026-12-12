package com.dlut.idut.data

import org.json.JSONArray

/**
 * 课表抓取器 —— 针对正方教务（jxgl.dlut.edu.cn）真实结构
 *
 * 结构已通过 adb logcat 从真机抓取确认（2026-11-29 21:42）
 *
 * 页面结构：
 *   .time-table-body
 *     .columns.weekday  × 7        ← 索引 0~6 = 周一~周日
 *       .card-view.common-card     ← 一节（或连堂）课
 *         .card-content-code       ← 课程号 1000326410820.01
 *         .card-content-info       ← 文本：课程名 / 教室 / 周次 / 星期 / 节次
 *
 * 卡片文本实测样例：
 *   "1000326410820.01 理论力学B 综合教学1号楼 综251 (9周) 1 (5,6) 上课组:默认组 人数:164/145"
 *   "1000305430010.01 工程训练A1 工程训练中心 车间 (1~8周) 1 (3,4,5,6,7,8) 上课组:默认组 人数:256/220"
 *   "1000310510160.1E 大学英语3A 英国历史与政治 综合教学1号楼 综518 (1~15(单)周) 4 (1,2) 上课组:默认组 人数:22/22"
 *
 * 解析要点：
 *   - 节次直接从 "(5,6)" 这种括号里读，不靠数位置
 *   - 周次在 "(9周)" / "(1~8周)" / "(1~15(单)周)" 里
 */
object CourseScraper {

    /**
     * 抓取脚本（同步返回 JSON）
     */
    val JS_SCRAPE = """
    (function() {
      function clean(s) {
        return (s || '').replace(/\u00a0/g, ' ').replace(/\s+/g, ' ').trim();
      }

      var cols = document.querySelectorAll('.time-table-body .columns.weekday');
      if (!cols.length) return '[]';

      var result = [];

      for (var c = 0; c < cols.length; c++) {
        var cards = cols[c].querySelectorAll('.card-view');
        for (var i = 0; i < cards.length; i++) {
          var card = cards[i];
          var codeEl = card.querySelector('.card-content-code');
          var code = clean(codeEl ? codeEl.textContent : '');

          var full = clean(card.innerText || card.textContent || '');
          if (code) full = full.replace(code, '').trim();
          if (!full) continue;

          // ---- 节次：最后一个 (数字,数字...) ----
          var secMatch = full.match(/\((\d+(?:,\d+)*)\)(?![\s\S]*\(\d+(?:,\d+)*\))/);
          var start = 0, end = 0;
          if (secMatch) {
            var nums = secMatch[1].split(',').map(function(x){ return parseInt(x, 10); });
            start = Math.min.apply(null, nums);
            end = Math.max.apply(null, nums);
          }

          // ---- 周次 ----
          var weekMatch = full.match(/\(([^()]*周[^()]*)\)/);
          var weeks = weekMatch ? weekMatch[1] : '';

          // ---- 星期 ----
          var day = c + 1;
          if (secMatch) {
            var before = full.substring(0, full.indexOf(secMatch[0])).trim();
            var dm = before.match(/(\d)\s*$/);
            if (dm) day = parseInt(dm[1], 10);
          }

          // ---- 课程名 / 教室 ----
          var rest = full
            .replace(/\([^()]*周[^()]*\)/g, ' ')
            .replace(/\(\d+(?:,\d+)*\)/g, ' ')
            .replace(/上课组[:\uff1a]\S*/g, ' ')
            .replace(/人数[:\uff1a][\d\/]*/g, ' ')
            .replace(/\s+/g, ' ')
            .trim();

          rest = rest.replace(/^\d\s+/, '').trim();

          var parts = rest.split(' ').filter(function(x){ return x.length > 0; });

          var name = '';
          var building = '';
          var room = '';

          if (parts.length > 0) {
            var nameParts = [];
            var idx = 0;
            for (; idx < parts.length; idx++) {
              if (/(楼|馆|中心|校区|教室|车间|实验室|场)/.test(parts[idx])) break;
              nameParts.push(parts[idx]);
            }
            name = nameParts.join(' ');
            if (idx < parts.length) {
              building = parts[idx];
              room = parts.slice(idx + 1).join(' ');
            }
          }

          if (!name) continue;

          result.push({
            name: name,
            code: code,
            building: building,
            room: room,
            weeks: weeks,
            day: day,
            start: start,
            end: end,
            raw: full.substring(0, 200)
          });
        }
      }

      return JSON.stringify(result);
    })();
    """.trimIndent()

    /** 解析 JS_SCRAPE 输出 */
    fun parse(json: String): List<Course> {
        val cleaned = json.trim()
            .removeSurrounding("\"")
            .replace("\\\"", "\"")
            .replace("\\\\", "\\")
            .replace("\\/", "/")
            .replace("\\u00a0", " ")

        if (cleaned.isBlank() || cleaned == "[]" || cleaned == "null") return emptyList()

        return runCatching {
            val arr = JSONArray(cleaned)
            val out = ArrayList<Course>(arr.length())

            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val name = o.optString("name").trim()
                if (name.isBlank()) continue

                val building = o.optString("building").trim()
                val room = o.optString("room").trim()
                val location = buildString {
                    if (building.isNotBlank()) append(building)
                    if (room.isNotBlank()) {
                        if (isNotEmpty()) append(" ")
                        append(room)
                    }
                }

                val day = o.optInt("day", 1).coerceIn(1, 7)
                val start = o.optInt("start", 0)
                var end = o.optInt("end", 0)
                if (start <= 0) continue
                if (end < start) end = start

                val weeks = o.optString("weeks")
                val pw = parseWeeks(weeks)

                out.add(
                    Course(
                        name = name,
                        teacher = "",
                        location = location,
                        dayOfWeek = day,
                        startSection = start.coerceIn(1, 12),
                        sectionCount = (end - start + 1).coerceAtLeast(1),
                        startWeek = pw.first,
                        endWeek = pw.second,
                        weekType = pw.third,
                        colorIndex = i % 8,
                        rawWeeks = weeks
                    )
                )
            }
            out.sortedWith(compareBy({ it.dayOfWeek }, { it.startSection }))
        }.getOrDefault(emptyList())
    }

    /**
     * 解析周次
     * "9"        → (9,9,0)
     * "1~8"      → (1,8,0)
     * "1~15(单)" → (1,15,1)
     * "1~2,4~8"  → (1,8,0)
     */
    private fun parseWeeks(w: String): Triple<Int, Int, Int> {
        if (w.isBlank()) return Triple(1, 20, 0)

        val type = when {
            w.contains("单") -> 1
            w.contains("双") -> 2
            else -> 0
        }

        val nums = Regex("\\d+").findAll(w)
            .mapNotNull { it.value.toIntOrNull() }
            .toList()

        if (nums.isEmpty()) return Triple(1, 20, type)
        if (nums.size == 1) return Triple(nums[0], nums[0], type)

        val min = nums.min()
        val max = nums.max()
        return Triple(min.coerceAtLeast(1), max.coerceAtLeast(min), type)
    }

    /** 导出页面结构（调试用） */
    val JS_STRUCTURE = """
    (function() {
      var out = [];
      var count = 0;
      function walk(el, depth) {
        if (count > 300 || depth > 12) return;
        if (!el || el.nodeType !== 1) return;
        var tag = el.tagName.toLowerCase();
        if (tag === 'script' || tag === 'style' || tag === 'svg') return;
        count++;
        var line = '';
        for (var i = 0; i < depth; i++) line += '  ';
        line += tag;
        if (el.id) line += '#' + el.id;
        if (el.className && typeof el.className === 'string') {
          var cls = el.className.trim().split(/\s+/).slice(0, 2).join('.');
          if (cls) line += '.' + cls;
        }
        var t = (el.innerText || '').replace(/\s+/g, ' ').trim();
        if (t && el.children.length === 0) line += ' <<' + t.substring(0, 30) + '>>';
        out.push(line);
        for (var j = 0; j < el.children.length; j++) walk(el.children[j], depth + 1);
      }
      walk(document.body, 0);
      return out.join('\n');
    })();
    """.trimIndent()

    /** 诊断脚本：输出每天每节的结构（调试用） */
    val JS_DIAG = """
    (function() {
      var out = [];
      function L(m) { out.push(m); }

      var cols = document.querySelectorAll('.time-table-body .columns.weekday');
      L('URL: ' + location.href);
      L('weekday 列数: ' + cols.length);

      for (var c = 0; c < cols.length; c++) {
        var cards = cols[c].querySelectorAll('.card-view');
        L('=== 第 ' + (c + 1) + ' 天: ' + cards.length + ' 张卡片 ===');
        for (var i = 0; i < cards.length; i++) {
          var t = (cards[i].innerText || '').replace(/\s+/g, ' ').trim();
          L('  ' + t.substring(0, 150));
        }
      }
      return out.join('\n');
    })();
    """.trimIndent()

    fun decodeJsString(raw: String): String {
        return raw
            .removeSurrounding("\"")
            .replace("\\n", "\n")
            .replace("\\t", "  ")
            .replace("\\\"", "\"")
            .replace("\\\\", "\\")
            .replace("\\/", "/")
            .replace("\\u003c", "<")
            .replace("\\u003e", ">")
    }
}
