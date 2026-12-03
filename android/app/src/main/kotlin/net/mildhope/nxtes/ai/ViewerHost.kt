package net.mildhope.nxtes.ai

import net.mildhope.nxtes.data.Document
import net.mildhope.nxtes.edit.PageText
import net.mildhope.nxtes.ink.PageSession
import net.mildhope.nxtes.ink.ToolState
import net.mildhope.nxtes.page.PageResources
import net.mildhope.nxtes.viewer.ViewportState

/** The open document, as the assistant reads and changes it. */
class ViewerHost(
    val document: Document,
    val ink: PageSession,
    val viewport: ViewportState,
    val resources: PageResources,
    val tools: ToolState,
    val pdfText: suspend (pageIndex: Int) -> PageText?,
    val open: (documentId: String, pageIndex: Int) -> Unit,
) {
    val currentPage get() = viewport.currentPage.coerceIn(0, (document.pages.size - 1).coerceAtLeast(0))
}
