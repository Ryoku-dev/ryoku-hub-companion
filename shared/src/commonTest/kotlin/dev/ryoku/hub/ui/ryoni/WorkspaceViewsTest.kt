package dev.ryoku.hub.ui

import kotlin.test.*

class WorkspaceViewsTest {
    private val files=listOf(ProjectFile("a","README.MD"),ProjectFile("b","src/feature/Play.kt"),
        ProjectFile("c","src/Readme.markdown"),ProjectFile("d","src-old/Main.kt"))

    @Test fun foldersListOnlyDirectChildrenKeepDistinctNamesAndRetainFileTickets() {
        val root=projectNodes(files,"","")
        assertEquals(listOf("src","src-old","README.MD"),root.map { it.path })
        assertNull(root.first().file)
        assertEquals(2,root.first().count)
        val src=projectNodes(files,"src","")
        assertEquals(listOf("src/feature","src/Readme.markdown"),src.map { it.path })
        assertEquals("c",src.last().file?.id)
        assertTrue(src.last().file!!.markdown)
        assertFalse(projectNodes(files,"src/feature","").single().file!!.markdown)
    }

    @Test fun searchFindsAllMatchesInsideAndOutsideCurrentFolder() {
        val results=projectNodes(files,"src/feature"," Readme ")
        assertEquals(listOf("a","c"),results.map {it.file?.id})
        assertEquals(emptyList(),projectNodes(files,"","missing"))
    }

    @Test fun boardKeepsWaitingItemsApartFromRunningAndCompletedWork() {
        fun lane(state:String)=WorkItem("Work","","Bot",state).lane
        assertEquals("Needs you",lane("ask"))
        assertEquals("Needs you",lane("held"))
        assertEquals("Running",lane("work"))
        assertEquals("Queued",lane("ready"))
        assertEquals("Finished",lane("done"))
    }

    @Test fun tokenCountsKeepSmallValuesExactAndScaleBeyondIntegerRange() {
        assertEquals("256",256L.compactCount())
        assertEquals("1.2K",1200L.compactCount())
        assertEquals("2M",2_000_000L.compactCount())
        assertEquals("30.5B",30_500_000_000L.compactCount())
    }
}
