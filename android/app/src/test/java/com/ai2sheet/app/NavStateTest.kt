package com.ai2sheet.app

import com.ai2sheet.app.ui.nav.AppRoute
import com.ai2sheet.app.ui.nav.NavState
import org.junit.Assert.assertEquals
import org.junit.Test

/** 纯 JVM：4 页路由与默认落地校验。 */
class NavStateTest {

    @Test
    fun defaultRouteIsRecord() {
        val state = NavState()
        assertEquals("record", state.currentRoute)
        assertEquals(AppRoute.Record, state.current)
    }

    @Test
    fun fourRoutesInOrder() {
        val routes = AppRoute.entries.map { it.route }
        assertEquals(listOf("record", "sheet", "edit", "mine"), routes)
    }

    @Test
    fun switchAcrossFourPages() {
        val state = NavState()
        for (route in AppRoute.entries) {
            state.select(route)
            assertEquals(route.route, state.currentRoute)
        }
        assertEquals("mine", state.currentRoute)
    }

    @Test
    fun unknownRouteFallsBackToRecord() {
        assertEquals(AppRoute.Record, AppRoute.fromRoute("discover"))
        assertEquals(AppRoute.Record, AppRoute.fromRoute(null))
        assertEquals(AppRoute.Sheet, AppRoute.fromRoute("sheet"))
    }
}
