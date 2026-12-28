package dev.ryoku.hub.ui

import kotlin.test.*

class ThreadGroupsTest {
    private val hub=Project("a","Ryoku Hub",false)
    private val tunes=Project("b","RyoTunes",false)
    private fun thread(id:String,project:Project,state:String="idle") =
        ThreadItem(id,"Topic $id",project.id,state,"","","")
    private val index=WorkIndex(listOf(hub,tunes),listOf(
        thread("1",hub),thread("2",tunes,"settled"),thread("3",tunes,"snoozed"),
        thread("4",hub,"working"),thread("5",tunes,"attention"),thread("6",hub)),emptyList())

    private fun rows(filter:ThreadFilter=ThreadFilter.Recent,project:String="",query:String="") =
        index.threadGroups(project,query,filter,setOf("6")).values.flatten().map { it.id }

    @Test fun priorityGroupsKeepDesktopOrderAndNeverDuplicateThreads() {
        assertEquals(listOf("5","4","6","1"),rows())
        assertEquals(listOf("4","6","1"),rows(project=hub.id))
        assertEquals(listOf("4"),rows(ThreadFilter.Working))
        assertEquals(listOf("5"),rows(ThreadFilter.Attention))
        assertEquals(listOf("6"),rows(ThreadFilter.Drafts))
        assertEquals(listOf("2","3"),rows(ThreadFilter.History))
    }

    @Test fun searchFindsProjectNamesAndHistoryWithoutLeakingAcrossTheSelectedProject() {
        assertEquals(listOf("5","2","3"),rows(query=" TUNES "))
        assertEquals(listOf("2"),rows(query="Topic 2"))
        assertEquals(emptyList(),rows(project=hub.id,query="tunes"))
        assertEquals(listOf("3"),rows(ThreadFilter.History,query="topic 3"))
    }

    // The number on the Drafts chip runs through the same filter the chip opens: it agrees across two
    // projects and with one chosen, begun rows ride on top, and a thread that only waits is none.
    @Test fun draftChipCountMatchesTheRowsUnderIt() {
        val drafts=setOf("1","2","6","no-such-thread")
        for (project in listOf("",hub.id,tunes.id)) {
            val shown=index.threadGroups(project,"",ThreadFilter.Drafts,drafts).values.flatten()
            assertEquals(shown.size+3,index.draftCount(project,drafts,3),"project $project")
        }
        assertEquals(2,index.threadGroups(hub.id,"",ThreadFilter.Drafts,drafts).values.sumOf { it.size })
        assertEquals(3,index.threadGroups("","",ThreadFilter.Drafts,drafts).values.sumOf { it.size })
        assertEquals(0,index.draftCount("",setOf(),0))
    }

    @Test fun workingThreadsAndDraftsStayVisiblePastTheOverviewLimit() {
        val focused=(1..5).map { thread(it.toString(),hub,"attention") }+
            thread("6",hub,"working")+thread("7",hub)+thread("8",hub)
        val threads=index.copy(threads=focused).threadGroups("","",ThreadFilter.Recent,setOf("7")).getValue(hub)
        assertEquals(7,threads.previewLimit(0,setOf("7")))
        assertEquals(7,threads.previewLimit(4,setOf("7")))
        assertEquals(0,threads.takeLast(1).previewLimit(4,emptySet()))
    }

    @Test fun menusFollowRyoniRestrictions() {
        assertEquals(listOf("settle","snooze"),thread("1",hub).organizeActions())
        assertEquals(listOf("snooze"),thread("2",hub,"working").organizeActions())
        assertTrue(thread("3",hub,"attention").organizeActions().isEmpty())
        assertEquals(listOf("reopen"),thread("4",hub,"settled").organizeActions())
        assertContains(thread("5",hub,"snoozed").organizeActions(),"wake")
    }

    @Test fun everyRowSaysHowItStands() {
        fun row(state:String,failed:Boolean=false,stopped:Boolean=false) =
            ThreadItem("a","A","local",state,"","","",failed=failed,stopped=stopped)
        assertEquals("Needs you",row("attention").standing(true))
        assertEquals("Working",row("working",true).standing(true))
        assertEquals("Failed",row("idle",true).standing(true))
        assertEquals("Stopped",row("idle",stopped=true).standing(false))
        assertEquals("Working",row("working",stopped=true).standing(true))
        assertEquals("Failed",row("idle",failed=true,stopped=true).standing(true))
        assertEquals("Stopped",row("idle",stopped=true).standing(true))
        assertEquals("Done",row("idle").standing(true))
        assertEquals("Settled",row("settled",true).standing(true))
        assertEquals("",row("idle").standing(false))
    }
}
