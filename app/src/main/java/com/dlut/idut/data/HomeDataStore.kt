package com.dlut.idut.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 首页数据的内存缓存
 *
 * 从 H5 页面抓到数据后存这里，首页订阅它自动刷新。
 */
object HomeDataStore {

    private val _data = MutableStateFlow<H5Extractor.HomeData?>(null)
    val data: StateFlow<H5Extractor.HomeData?> = _data.asStateFlow()

    private val _lastSync = MutableStateFlow(0L)
    val lastSync: StateFlow<Long> = _lastSync.asStateFlow()

    fun set(d: H5Extractor.HomeData) {
        _data.value = d
        _lastSync.value = System.currentTimeMillis()
    }

    fun clear() {
        _data.value = null
        _lastSync.value = 0L
    }
}
