package com.ai2sheet.app.ui.nav

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * 顶层导航状态。与 Compose 解耦，便于纯 JVM 单测验证 4 页切换。
 */
class NavState(initial: AppRoute = AppRoute.default) {

    var current: AppRoute by mutableStateOf(initial)
        private set

    val currentRoute: String get() = current.route

    fun select(route: AppRoute) {
        current = route
    }

    fun selectByRoute(route: String?): AppRoute {
        val target = AppRoute.fromRoute(route)
        current = target
        return target
    }
}
