package com.eevdf.capabilities.designsystem.entities

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CardThemeTest {

    @Test fun `every theme has a spec and a palette in light and dark`() {
        for (t in CardTheme.values()) {
            assertEquals(t, CardThemes.spec(t).theme)
            CardPalettes.of(t, night = false)
            CardPalettes.of(t, night = true)
        }
    }

    @Test fun `ids and labels are unique and read back`() {
        assertEquals(CardTheme.values().size, CardTheme.values().map { it.id }.toSet().size)
        assertEquals(CardTheme.values().size, CardTheme.labels.toSet().size)
        for (t in CardTheme.values()) {
            assertEquals(t, CardTheme.fromId(t.id))
            assertEquals(t, CardTheme.fromLabel(t.label))
        }
        assertEquals(CardTheme.MATERIAL, CardTheme.fromId(null))
        assertEquals(CardTheme.MATERIAL, CardTheme.fromId("nope"))
        assertEquals(CardTheme.MATERIAL, CardTheme.fromLabel("nope"))
        assertEquals("Material", CardTheme.labels.first())
        assertEquals(CardTheme.MATERIAL, CardTheme.fromId("default"))   // saved by 7.1.0
    }

    @Test fun `the edit variant defaults to isolated and reads back`() {
        assertEquals(EditVariant.ISOLATED, EditVariant.fromId(null))
        assertEquals(EditVariant.ISOLATED, EditVariant.fromId("nope"))
        assertEquals(EditVariant.ISOLATED, EditVariant.fromLabel("nope"))
        assertEquals(listOf("Isolated", "Merged"), EditVariant.labels)
        for (v in EditVariant.values()) {
            assertEquals(v, EditVariant.fromId(v.id))
            assertEquals(v, EditVariant.fromLabel(v.label))
        }
    }

    @Test fun `the material version defaults to 2 and reads back`() {
        assertEquals(MaterialVersion.M2, MaterialVersion.DEFAULT)
        assertEquals(MaterialVersion.M2, MaterialVersion.fromId(null))
        assertEquals(MaterialVersion.M2, MaterialVersion.fromId("nope"))
        assertEquals(MaterialVersion.M2, MaterialVersion.fromLabel("nope"))
        assertEquals(listOf("Material 1", "Material 2", "Material 3"), MaterialVersion.labels)
        for (v in MaterialVersion.values()) {
            assertEquals(v, MaterialVersion.fromId(v.id))
            assertEquals(v, MaterialVersion.fromLabel(v.label))
        }
        assertEquals(MaterialVersion.M2, CardThemes.spec(CardTheme.MATERIAL).version)
    }

    @Test fun `material 1 and 3 restyle the whole page, material 2 keeps the app's own`() {
        val m1 = CardThemes.spec(CardTheme.MATERIAL, MaterialVersion.M1)
        val m3 = CardThemes.spec(CardTheme.MATERIAL, MaterialVersion.M3)
        assertTrue(m1.cornerDp != null && m3.cornerDp != null)
        assertTrue(m1.toggleInHeader && m3.toggleInHeader)
        assertNotEquals(m1.buttons, m3.buttons)
        assertNotEquals(m1.slider, m3.slider)
        assertEquals(0, CardPalettes.of(CardTheme.MATERIAL, false).page)
        assertTrue(CardPalettes.of(CardTheme.MATERIAL, false, MaterialVersion.M1).page != 0)
        assertTrue(CardPalettes.of(CardTheme.MATERIAL, true, MaterialVersion.M3).page != 0)
        assertEquals(CardThemes.spec(CardTheme.CARBON), CardThemes.spec(CardTheme.CARBON, MaterialVersion.M1))   // version only matters to Material
    }

    @Test fun `the material theme changes nothing`() {
        val d = CardThemes.spec(CardTheme.MATERIAL)
        assertEquals(Chrome.PLAIN, d.chrome)
        assertEquals(null, d.cornerDp)
        assertEquals(false, d.toggleInHeader)
        assertEquals(TextFieldLayout.FLOATING_OUTLINE, d.text)
        assertEquals(ToggleLayout.MATERIAL, d.toggle)
    }

    /** A theme is not only colors: no two themes may arrange the same component the same way. */
    @Test fun `no two themes arrange text, number, time, toggle or card the same way`() {
        val specs = CardThemes.all()
        assertEquals(CardTheme.values().size + MaterialVersion.values().size - 1, specs.size)
        assertEquals(specs.size, specs.map { it.text }.toSet().size)
        assertEquals(specs.size, specs.map { it.number }.toSet().size)
        assertEquals(specs.size, specs.map { it.duration }.toSet().size)
        assertEquals(specs.size, specs.map { it.toggle }.toSet().size)
        assertEquals(specs.size, specs.map { it.chrome }.toSet().size)
    }

    @Test fun `every non-default theme sets its own corner and keeps the toggle in the header`() {
        for (s in CardThemes.all().filter { it.version != MaterialVersion.M2 && it.theme != CardTheme.MATERIAL || it.version == MaterialVersion.M1 || it.version == MaterialVersion.M3 }) {
            val t = s.theme
            assertTrue("${t.id} needs a corner", s.cornerDp != null)
            assertTrue("${t.id} keeps the toggle in the header", s.toggleInHeader)
        }
        assertEquals(0, CardThemes.spec(CardTheme.CARBON).cornerDp)
    }

    @Test fun `light and dark palettes differ and keep text readable against the surface`() {
        for (spec in CardThemes.all()) {
            val t = spec.theme
            val v = spec.version ?: MaterialVersion.DEFAULT
            val light = CardPalettes.of(t, night = false, version = v)
            val dark = CardPalettes.of(t, night = true, version = v)
            assertNotEquals("${t.id} surface", light.surface, dark.surface)
            assertNotEquals("${t.id} text", light.text, dark.text)
            assertTrue("${t.id} light contrast", contrast(light.text, light.surface) >= 4.5)
            assertTrue("${t.id} dark contrast", contrast(dark.text, dark.surface) >= 4.5)
            assertTrue("${t.id} light muted contrast", contrast(light.muted, light.surface) >= 3.0)
            assertTrue("${t.id} dark muted contrast", contrast(dark.muted, dark.surface) >= 3.0)
        }
    }

    @Test fun `chart colors read on every look's card and differ between looks`() {
        val seen = HashSet<List<Int>>()
        for (spec in CardThemes.all()) {
            val v = spec.version ?: MaterialVersion.DEFAULT
            for (night in listOf(false, true)) {
                val p = CardPalettes.of(spec.theme, night, v)
                val cc = ChartPalettes.of(spec.theme, night, v)
                val asDay = spec.theme == CardTheme.MATERIAL && v == MaterialVersion.M2 && !night   // the colors the screen always had
                val colors = listOf(cc.cognitive, cc.physical, cc.emotional) + Tone.values().map { cc.tone(it) }
                if (!asDay) for ((i, col) in colors.withIndex()) {
                    assertTrue("${spec.theme.id}/$v night=$night color #$i contrast", contrast(col, p.surface) >= 3.0)
                }
                assertEquals(5, cc.heat.size)
                assertTrue(cc.heat(0) == cc.heat[0] && cc.heat(100) == cc.heat[4] && cc.heat(60) == cc.heat[3])
                if (!night) assertTrue("${spec.theme.id}/$v series are new", seen.add(listOf(cc.cognitive, cc.physical, cc.emotional)))
            }
        }
    }

    @Test fun `every look has its own page and bar except material 2`() {
        for (spec in CardThemes.all()) {
            val v = spec.version ?: MaterialVersion.DEFAULT
            for (night in listOf(false, true)) {
                val p = CardPalettes.of(spec.theme, night, v)
                if (spec.theme == CardTheme.MATERIAL && v == MaterialVersion.M2) { assertEquals(0, p.page); continue }
                assertTrue("${spec.theme.id}/$v page", p.page != 0)
                assertTrue("${spec.theme.id}/$v bar text", contrast(p.onBar, p.bar) >= 3.0)   // a bar title is large text (Material 1: white on teal)
            }
        }
    }

    @Test fun `hms splits and adds back`() {
        assertEquals(Hms(1, 30, 0), Hms.of(5400))
        assertEquals(5400, Hms(1, 30, 0).total)
        assertEquals(Hms(0, 0, 59), Hms.of(59))
        assertEquals(Hms(0, 0, 0), Hms.of(-5))
        assertEquals(90061, Hms.of(90061).total)
        assertEquals(Hms(25, 1, 1), Hms.of(90061))
    }

    @Test fun `controls report edits and not code writes`() {
        val n = NumberControl(0, 100)
        val got = ArrayList<Int?>()
        n.onChange { got += it }
        n.set(40)
        assertEquals(40, n.value)
        assertEquals(emptyList<Int?>(), got)
        n.edited(41)
        assertEquals(listOf<Int?>(41), got)
        assertEquals(41, n.value)

        val d = DurationControl()
        val secs = ArrayList<Int>()
        d.onChange { secs += it }
        d.set(5400)
        assertEquals(5400, d.seconds)
        assertEquals(emptyList<Int>(), secs)
        d.edited(61)
        assertEquals(listOf(61), secs)
        d.set(-3)
        assertEquals(0, d.seconds)
    }

    /** WCAG contrast ratio of two opaque ARGB colors. */
    private fun contrast(a: Int, b: Int): Double {
        val la = luminance(a)
        val lb = luminance(b)
        return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
    }

    private fun luminance(argb: Int): Double {
        fun ch(shift: Int): Double {
            val v = ((argb shr shift) and 0xFF) / 255.0
            return if (v <= 0.03928) v / 12.92 else Math.pow((v + 0.055) / 1.055, 2.4)
        }
        return 0.2126 * ch(16) + 0.7152 * ch(8) + 0.0722 * ch(0)
    }
}
