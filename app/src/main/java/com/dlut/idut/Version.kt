package com.dlut.idut

/**
 * 版本信息（单一数据源）
 *
 * 发版规则：
 *   - 每次改动 +0.0.1（0.3.0 → 0.3.1 → 0.3.2 …）
 *   - 积累到重要里程碑时跳号（0.3.x → 0.4.0）
 *   - 同步修改 app/build.gradle.kts 里的 versionName 和 versionCode
 *
 * 更新日志见项目根目录 UPDATE_LOG.md
 */
object Version {
    const val NAME = "1.0.0"
    const val CODE = 1000

    /** 构建时间戳，方便判断装的是不是最新包 */
    const val BUILD_TAG = "2026-12-11 23:27"
}
