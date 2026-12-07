package net.mildhope.nxtes.edit

import androidx.compose.ui.geometry.Offset
import net.mildhope.nxtes.data.PageContent
import net.mildhope.nxtes.data.TextBox
import net.mildhope.nxtes.page.PageResources
import org.junit.Assert.assertEquals
import org.junit.Test

class SelectionCentreTest {
    private val resources = object : PageResources {
        override fun bitmap(blob: String) = null

        override fun typeface(font: String) = error("unused")
    }

    private fun moved(to: Offset): Pair<SelectionState, Float> {
        val box = TextBox("t", "Title", x = 100f, y = 100f, width = 200f, height = 40f)
        val content = PageContent(objects = listOf(box))
        val selection = SelectionState()
        selection.select("p", Picked(objects = setOf("t")), content)
        selection.startDrag(Handle.BODY, Offset(200f, 120f), content)
        selection.drag(to, resources, width = 600f, height = 800f)
        return selection to selection.preview.map(200f, 120f).first
    }

    @Test
    fun aMoveNearTheMiddleSnapsOntoIt() {
        val (selection, centre) = moved(Offset(296f, 140f))
        assertEquals(300f, centre, 0.01f)
        assertEquals(true to false, selection.centred)
    }

    @Test
    fun aMoveAwayFromTheMiddleStaysPut() {
        val (selection, centre) = moved(Offset(280f, 140f))
        assertEquals(280f, centre, 0.01f)
        assertEquals(false to false, selection.centred)
    }
}
