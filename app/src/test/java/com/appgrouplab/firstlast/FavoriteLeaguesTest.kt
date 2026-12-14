package com.appgrouplab.firstlast

import com.appgrouplab.firstlast.model.FavoriteLeagues
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FavoriteLeaguesTest {

    private val all = setOf("premier", "laliga", "liga1")

    @Test fun `null incluye cualquier liga, tambien una nueva`() =
        assertTrue(FavoriteLeagues.contains(null, "liga_nueva"))

    @Test fun `desmarcar desde todas deja el resto`() =
        assertEquals(setOf("premier", "liga1"), FavoriteLeagues.toggle(null, all, "laliga", false))

    @Test fun `volver a marcar todas vuelve a null`() =
        assertNull(FavoriteLeagues.toggle(setOf("premier", "liga1"), all, "laliga", true))

    @Test fun `no se puede desmarcar la ultima`() =
        assertEquals(setOf("liga1"), FavoriteLeagues.toggle(setOf("liga1"), all, "liga1", false))

    @Test fun `una liga nueva no entra si el usuario eligio algunas`() =
        assertFalse(FavoriteLeagues.contains(setOf("liga1"), "liga_nueva"))
}
