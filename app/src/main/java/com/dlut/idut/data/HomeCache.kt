package com.dlut.idut.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 首页数据缓存（进程级单例）
 *
 * 解决的问题：
 *   原先每个页面用 LaunchedEffect(Unit) 拉数据，导致
 *   「首页 ↔ 我的 ↔ 课表」来回切换时反复请求，体感很差。
 *
 * 采用的策略（业界常见做法）：
 *   1. **内存缓存 + 时效窗口**：N 分钟内复用缓存，不重复请求
 *   2. **单飞（single-flight）**：并发请求合并成一次，避免竞态
 *   3. **状态预热**：页面进入时先渲染缓存，再决定是否需要后台刷新
 *   4. **手动下拉/点击刷新**：用户主动触发时无视时效
 *
 * 时效窗口设为 3 分钟：
 *   - 太短（<1 分钟）失去意义
 *   - 太长（>10 分钟）数据不新鲜
 *   - 余额/流量这类数据 3 分钟足够
 */
object HomeCache {

    /** 缓存有效期：3 分钟 */
    private const val TTL_MS = 3 * 60 * 1000L

    private val _data = MutableStateFlow<HomeRepo.HomeSnapshot?>(null)
    val data: StateFlow<HomeRepo.HomeSnapshot?> = _data.asStateFlow()

    private var lastFetchAt = 0L

    /** 并发锁：同一时刻只允许一个请求在飞 */
    private val mutex = Mutex()

    /** 缓存是否仍然新鲜 */
    fun isFresh(): Boolean =
        _data.value != null && System.currentTimeMillis() - lastFetchAt < TTL_MS

    /** 距离下次可刷新还有多少秒（0 表示可以刷新） */
    fun secondsUntilStale(): Long {
        if (_data.value == null) return 0
        val left = TTL_MS - (System.currentTimeMillis() - lastFetchAt)
        return (left / 1000).coerceAtLeast(0)
    }

    /**
     * 获取数据
     *
     * @param force true = 无视缓存强制刷新（用户主动刷新时用）
     * @return 最新的快照
     */
    suspend fun load(
        context: Context,
        force: Boolean = false
    ): HomeRepo.HomeSnapshot {
        // 缓存新鲜且非强制 → 直接返回，不发网络请求
        if (!force && isFresh()) {
            return _data.value!!
        }

        // 单飞：并发调用会排队，只有第一个真正执行请求
        return mutex.withLock {
            // 拿到锁后再检查一次（可能刚被别人刷新过）
            if (!force && isFresh()) {
                return@withLock _data.value!!
            }

            val fresh = HomeRepo.fetchAll(context)
            _data.value = fresh
            // 即使失败也记录时间，避免失败时疯狂重试
            lastFetchAt = System.currentTimeMillis()
            fresh
        }
    }

    /** 登录成功后清空缓存，确保拿到新数据 */
    fun invalidate() {
        lastFetchAt = 0L
        _data.value = null
    }
}
