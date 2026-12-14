package com.appgrouplab.firstlast

import com.appgrouplab.firstlast.model.ZoneLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ZoneLabelTest {

    @Test fun `zonas reales de ESPN`() {
        assertEquals("🏆 Zona de Champions", ZoneLabel.of("Champions League"))
        assertEquals("🏆 Previa de Champions", ZoneLabel.of("Champions League qualifying"))
        assertEquals("🌍 Zona de Europa League", ZoneLabel.of("Europa League"))
        assertEquals("🌍 Zona de Conference League", ZoneLabel.of("Conference League qualifying"))
        assertEquals("⬇️ Zona de descenso", ZoneLabel.of("Relegation"))
        assertEquals("⬇️ Descendido", ZoneLabel.of("Relegated"))
        assertEquals("⚠️ Promoción por no descender", ZoneLabel.of("Relegation playoff"))
        assertEquals("✅ Zona de liguilla", ZoneLabel.of("Qualifies for playoffs"))
    }

    @Test fun `sin zona o desconocida no se muestra`() {
        assertNull(ZoneLabel.of(null))
        assertNull(ZoneLabel.of("Something else"))
    }
}
