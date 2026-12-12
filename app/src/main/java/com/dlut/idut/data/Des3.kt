package com.dlut.idut.data

/**
 * 3DES 加密 —— 严格复刻 CAS 登录页 `/cas/comm/js/des.js` 的 `strEnc`
 *
 * 【为什么自己实现】
 *   des.js 的密钥派生方式与 JCE 标准 3DES 不同：
 *   - key 先按 4 字符一组转成 32 位整数，再展开成位数组
 *   - 每 64 位构成一个 DES 轮密钥
 *   - 数据按 64 位分块循环加密
 *   所以不能直接用 Cipher.getInstance("DESede")，必须按位实现。
 *
 * 【调用方式】
 *   pword = Des3.strEnc(username + password + lt, "1", "2", "3")
 *
 * 【正确性验证】
 *   Des3Test 用官方 des.js 实际运行结果作为断言基准。
 */
object Des3 {

    /** 对外入口，与 des.js 的 strEnc 等价 */
    fun strEnc(data: String, firstKey: String, secondKey: String, thirdKey: String): String {
        if (data.isEmpty()) return ""

        val k1 = getKeyBlocks(firstKey)
        val k2 = getKeyBlocks(secondKey)
        val k3 = getKeyBlocks(thirdKey)

        val sb = StringBuilder()
        var i = 0
        while (i < data.length) {
            // 每 4 个字符一组，strToBt 得到 64 位
            val end = minOf(i + 4, data.length)
            var out = strToBt(data.substring(i, end))

            for (k in k1) out = desEncrypt(out, k)
            for (k in k2) out = desEncrypt(out, k)
            for (k in k3) out = desEncrypt(out, k)

            // 64 位 → 16 个 hex 字符
            for (n in 0 until 16) {
                var v = 0
                for (b in 0 until 4) {
                    v = (v shl 1) or out[n * 4 + b]
                }
                sb.append(Integer.toHexString(v).uppercase())
            }
            i += 4
        }
        return sb.toString()
    }

    /**
     * 用一整串密钥位依次做 DES 加密
     *
     * 严格对应 des.js：`for(x = 0; x < firstLength; x++) tempBt = enc(tempBt, firstKeyBt[x])`
     * 其中 firstKeyBt[x] 是「32 位一份」的密钥块，但 enc() 内部
     * 按 64 位读取（PC-1 表只索引前 64 位，超出部分补 0）。
     */
    private fun applyKeySequence(data: IntArray, keyBits: IntArray): IntArray {
        var out = data
        // 每 32 位构成一个密钥块
        var offset = 0
        while (offset < keyBits.size) {
            val key = IntArray(64)
            for (k in 0 until 32) {
                if (offset + k < keyBits.size) key[k] = keyBits[offset + k]
            }
            out = desEncrypt(out, key)
            offset += 32
        }
        return out
    }

    /**
     * 字符串 → 64 位数组
     *
     * 严格对应 des.js 的 strToBt：
     *   - 输入长度 <= 4：逐字符填 16 位，不足部分补 0，总长度固定 64
     *   - 输入长度 > 4：只取前 4 个字符
     */
    private fun strToBt(str: String): IntArray {
        val bt = IntArray(64)
        val leng = minOf(str.length, 4)
        for (i in 0 until 4) {
            val k = if (i < leng) str[i].code else 0
            for (j in 0 until 16) {
                bt[i * 16 + j] = (k shr (15 - j)) and 1
            }
        }
        return bt
    }

    /**
     * 密钥字符串 → 若干 64 位密钥块
     *
     * 严格对应 des.js 的 getKeyBytes：
     *   每 4 个字符一组调用 strToBt（得到 64 位），余数再单独一组。
     *   例如 "1" → [strToBt("1")]，共 **1 个** 64 位块。
     */
    private fun getKeyBlocks(key: String): List<IntArray> {
        val blocks = ArrayList<IntArray>()
        var i = 0
        while (i < key.length) {
            val end = minOf(i + 4, key.length)
            blocks.add(strToBt(key.substring(i, end)))
            i += 4
        }
        if (blocks.isEmpty()) blocks.add(IntArray(64))
        return blocks
    }

    // ==================== DES 核心 ====================

    private fun desEncrypt(dataBits: IntArray, keyBits: IntArray): IntArray {
        val keys = generateKeys(keyBits)
        val ip = initPermute(dataBits)

        var left = IntArray(32) { ip[it] }
        var right = IntArray(32) { ip[32 + it] }

        for (round in 0 until 16) {
            val tempLeft = left.copyOf()
            left = right.copyOf()

            val expanded = expandPermute(right)
            val xored = IntArray(48) { expanded[it] xor keys[round][it] }
            val sBoxed = sBoxPermute(xored)
            val pBoxed = pPermute(sBoxed)
            right = IntArray(32) { pBoxed[it] xor tempLeft[it] }
        }

        val finalData = IntArray(64)
        for (i in 0 until 32) {
            finalData[i] = right[i]
            finalData[32 + i] = left[i]
        }
        return finallyPermute(finalData)
    }

    private val IP = intArrayOf(
        58, 50, 42, 34, 26, 18, 10, 2, 60, 52, 44, 36, 28, 20, 12, 4,
        62, 54, 46, 38, 30, 22, 14, 6, 64, 56, 48, 40, 32, 24, 16, 8,
        57, 49, 41, 33, 25, 17, 9, 1, 59, 51, 43, 35, 27, 19, 11, 3,
        61, 53, 45, 37, 29, 21, 13, 5, 63, 55, 47, 39, 31, 23, 15, 7
    )

    private val FP = intArrayOf(
        40, 8, 48, 16, 56, 24, 64, 32, 39, 7, 47, 15, 55, 23, 63, 31,
        38, 6, 46, 14, 54, 22, 62, 30, 37, 5, 45, 13, 53, 21, 61, 29,
        36, 4, 44, 12, 52, 20, 60, 28, 35, 3, 43, 11, 51, 19, 59, 27,
        34, 2, 42, 10, 50, 18, 58, 26, 33, 1, 41, 9, 49, 17, 57, 25
    )

    private val PC1 = intArrayOf(
        57, 49, 41, 33, 25, 17, 9, 1, 58, 50, 42, 34, 26, 18,
        10, 2, 59, 51, 43, 35, 27, 19, 11, 3, 60, 52, 44, 36,
        63, 55, 47, 39, 31, 23, 15, 7, 62, 54, 46, 38, 30, 22,
        14, 6, 61, 53, 45, 37, 29, 21, 13, 5, 28, 20, 12, 4
    )

    /**
     * PC-2 索引（0 基，直接对应 des.js 里 tempKey[m] = key[XX] 的 XX）
     */
    private val PC2 = intArrayOf(
        13, 16, 10, 23, 0, 4, 2, 27, 14, 5, 20, 9,
        22, 18, 11, 3, 25, 7, 15, 6, 26, 19, 12, 1,
        40, 51, 30, 36, 46, 54, 29, 39, 50, 44, 32, 47,
        43, 48, 38, 55, 33, 52, 45, 41, 49, 35, 28, 31
    )

    private val E = intArrayOf(
        32, 1, 2, 3, 4, 5, 4, 5, 6, 7, 8, 9,
        8, 9, 10, 11, 12, 13, 12, 13, 14, 15, 16, 17,
        16, 17, 18, 19, 20, 21, 20, 21, 22, 23, 24, 25,
        24, 25, 26, 27, 28, 29, 28, 29, 30, 31, 32, 1
    )

    private val P = intArrayOf(
        16, 7, 20, 21, 29, 12, 28, 17, 1, 15, 23, 26,
        5, 18, 31, 10, 2, 8, 24, 14, 32, 27, 3, 9,
        19, 13, 30, 6, 22, 11, 4, 25
    )

    private fun initPermute(input: IntArray): IntArray =
        IntArray(64) { input[IP[it] - 1] }

    private fun finallyPermute(input: IntArray): IntArray =
        IntArray(64) { input[FP[it] - 1] }

    private fun expandPermute(right: IntArray): IntArray =
        IntArray(48) { right[E[it] - 1] }

    private fun pPermute(sBoxed: IntArray): IntArray =
        IntArray(32) { sBoxed[P[it] - 1] }

    /**
     * 生成 16 轮子密钥
     *
     * 严格照搬 des.js：
     *   for(i=0;i<7;i++) for(j=0,k=7;j<8;j++,k--) key[i*8+j] = keyByte[8*k+i]
     *   —— 这不是标准 PC-1，而是按 8x8 矩阵转置后再取 7x8，
     *      所以不能套用标准 DES 的 PC-1 表，必须原样实现。
     */
    private fun generateKeys(keyByte: IntArray): Array<IntArray> {
        val key = IntArray(56)
        val keys = Array(16) { IntArray(48) }

        // 第一步：按 8x8 转置取前 7 行（每行 8 个）
        for (i in 0 until 7) {
            var k = 7
            for (j in 0 until 8) {
                val srcIdx = 8 * k + i
                key[i * 8 + j] = if (srcIdx < keyByte.size) keyByte[srcIdx] else 0
                k--
            }
        }

        val loop = intArrayOf(1, 1, 2, 2, 2, 2, 2, 2, 1, 2, 2, 2, 2, 2, 2, 1)

        for (round in 0 until 16) {
            // 循环左移
            for (r in 0 until loop[round]) {
                val tempLeft = key[0]
                val tempRight = key[28]
                for (k in 0 until 27) {
                    key[k] = key[k + 1]
                    key[28 + k] = key[29 + k]
                }
                key[27] = tempLeft
                key[55] = tempRight
            }

            // PC-2：从 56 位中挑 48 位（官方硬编码的索引表）
            val t = IntArray(48)
            for (m in 0 until 48) {
                t[m] = key[PC2[m]]
            }
            keys[round] = t
        }
        return keys
    }

    /** 调试用：打印任意输入的中间值 */
    fun debugDump(data: String, key: String): String {
        val d = strToBt(data)
        val k = getKeyBlocks(key)[0]
        val keys = generateKeys(k)
        val ip = initPermute(d)
        val l0 = ip.copyOfRange(0, 32)
        val r0 = ip.copyOfRange(32, 64)
        val e = expandPermute(r0)
        val x = IntArray(48) { e[it] xor keys[0][it] }
        val sb = sBoxPermute(x)
        val p = pPermute(sb)
        fun s(a: IntArray) = a.joinToString("")
        return buildString {
            appendLine("key0前32: " + s(k.copyOfRange(0, 32)))
            appendLine("key0后32: " + s(k.copyOfRange(32, 64)))
            appendLine("keys0:    " + s(keys[0]))
            appendLine("IP:       " + s(ip))
            appendLine("L0:       " + s(l0))
            appendLine("R0:       " + s(r0))
            appendLine("E(R0):    " + s(e))
            appendLine("E^K:      " + s(x))
            appendLine("S盒:      " + s(sb))
            appendLine("P:        " + s(p))
        }
    }

    // ===== S 盒（8 个，行主序 4×16，与 des.js 一致）=====

    private val S1 = intArrayOf(
        14, 4, 13, 1, 2, 15, 11, 8, 3, 10, 6, 12, 5, 9, 0, 7,
        0, 15, 7, 4, 14, 2, 13, 1, 10, 6, 12, 11, 9, 5, 3, 8,
        4, 1, 14, 8, 13, 6, 2, 11, 15, 12, 9, 7, 3, 10, 5, 0,
        15, 12, 8, 2, 4, 9, 1, 7, 5, 11, 3, 14, 10, 0, 6, 13
    )
    private val S2 = intArrayOf(
        15, 1, 8, 14, 6, 11, 3, 4, 9, 7, 2, 13, 12, 0, 5, 10,
        3, 13, 4, 7, 15, 2, 8, 14, 12, 0, 1, 10, 6, 9, 11, 5,
        0, 14, 7, 11, 10, 4, 13, 1, 5, 8, 12, 6, 9, 3, 2, 15,
        13, 8, 10, 1, 3, 15, 4, 2, 11, 6, 7, 12, 0, 5, 14, 9
    )
    private val S3 = intArrayOf(
        10, 0, 9, 14, 6, 3, 15, 5, 1, 13, 12, 7, 11, 4, 2, 8,
        13, 7, 0, 9, 3, 4, 6, 10, 2, 8, 5, 14, 12, 11, 15, 1,
        13, 6, 4, 9, 8, 15, 3, 0, 11, 1, 2, 12, 5, 10, 14, 7,
        1, 10, 13, 0, 6, 9, 8, 7, 4, 15, 14, 3, 11, 5, 2, 12
    )
    private val S4 = intArrayOf(
        7, 13, 14, 3, 0, 6, 9, 10, 1, 2, 8, 5, 11, 12, 4, 15,
        13, 8, 11, 5, 6, 15, 0, 3, 4, 7, 2, 12, 1, 10, 14, 9,
        10, 6, 9, 0, 12, 11, 7, 13, 15, 1, 3, 14, 5, 2, 8, 4,
        3, 15, 0, 6, 10, 1, 13, 8, 9, 4, 5, 11, 12, 7, 2, 14
    )
    private val S5 = intArrayOf(
        2, 12, 4, 1, 7, 10, 11, 6, 8, 5, 3, 15, 13, 0, 14, 9,
        14, 11, 2, 12, 4, 7, 13, 1, 5, 0, 15, 10, 3, 9, 8, 6,
        4, 2, 1, 11, 10, 13, 7, 8, 15, 9, 12, 5, 6, 3, 0, 14,
        11, 8, 12, 7, 1, 14, 2, 13, 6, 15, 0, 9, 10, 4, 5, 3
    )
    private val S6 = intArrayOf(
        12, 1, 10, 15, 9, 2, 6, 8, 0, 13, 3, 4, 14, 7, 5, 11,
        10, 15, 4, 2, 7, 12, 9, 5, 6, 1, 13, 14, 0, 11, 3, 8,
        9, 14, 15, 5, 2, 8, 12, 3, 7, 0, 4, 10, 1, 13, 11, 6,
        4, 3, 2, 12, 9, 5, 15, 10, 11, 14, 1, 7, 6, 0, 8, 13
    )
    private val S7 = intArrayOf(
        4, 11, 2, 14, 15, 0, 8, 13, 3, 12, 9, 7, 5, 10, 6, 1,
        13, 0, 11, 7, 4, 9, 1, 10, 14, 3, 5, 12, 2, 15, 8, 6,
        1, 4, 11, 13, 12, 3, 7, 14, 10, 15, 6, 8, 0, 5, 9, 2,
        6, 11, 13, 8, 1, 4, 10, 7, 9, 5, 0, 15, 14, 2, 3, 12
    )
    private val S8 = intArrayOf(
        13, 2, 8, 4, 6, 15, 11, 1, 10, 9, 3, 14, 5, 0, 12, 7,
        1, 15, 13, 8, 10, 3, 7, 4, 12, 5, 6, 11, 0, 14, 9, 2,
        7, 11, 4, 1, 9, 12, 14, 2, 0, 6, 10, 13, 15, 3, 5, 8,
        2, 1, 14, 7, 4, 10, 8, 13, 15, 12, 9, 0, 3, 5, 6, 11
    )

    private val S_BOXES = arrayOf(S1, S2, S3, S4, S5, S6, S7, S8)

    private fun sBoxPermute(input: IntArray): IntArray {
        val out = IntArray(32)
        for (m in 0 until 8) {
            val row = input[m * 6] * 2 + input[m * 6 + 5]
            val col = input[m * 6 + 1] * 8 + input[m * 6 + 2] * 4 +
                    input[m * 6 + 3] * 2 + input[m * 6 + 4]
            val v = S_BOXES[m][row * 16 + col]
            out[m * 4] = (v shr 3) and 1
            out[m * 4 + 1] = (v shr 2) and 1
            out[m * 4 + 2] = (v shr 1) and 1
            out[m * 4 + 3] = v and 1
        }
        return out
    }
}
