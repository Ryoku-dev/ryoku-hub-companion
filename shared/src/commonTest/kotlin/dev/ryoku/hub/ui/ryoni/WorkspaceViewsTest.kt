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
        assertEquals("Paused",lane("held"))
        assertEquals("Needs you",lane("review"))
        assertEquals("Running",lane("work"))
        assertEquals("Queued",lane("ready"))
        assertEquals("Finished",lane("done"))
    }

    // A broken run is held so it can be tried again, but nobody paused it.
    @Test fun aFailedRunIsNotCalledPaused() {
        val held=WorkItem("Work","","Bot","held")
        assertEquals("Paused",held.status)
        assertEquals("Review",held.copy(state="review").status)
        assertEquals("Failed",held.copy(failed=true).status)
        assertEquals("Needs you",held.copy(failed=true).lane)
    }

    @Test fun onlyARequestThatWaitsSaysNothingRuns() {
        fun card(kind:String,title:String)=Review("a","","Ryoni",kind,title,"",emptyList(),emptyList())
        assertTrue(card("confirm","Send a message").waits)
        assertTrue(card("desktop","Continue on your computer").waits)
        assertFalse(card("desktop","Cache the pages").waits)
    }

    @Test fun tokenCountsKeepSmallValuesExactAndScaleBeyondIntegerRange() {
        assertEquals("256",256L.compactCount())
        assertEquals("1.2K",1200L.compactCount())
        assertEquals("2M",2_000_000L.compactCount())
        assertEquals("30.5B",30_500_000_000L.compactCount())
    }

    // A computer that does not answer takes its own actions with it. Sending does not go: the phone keeps
    // the words in its outbox and hands them over when the computer answers, which is the whole point.
    @Test fun onlyTheComputersOwnControlsGoAwayWhileItIsSilent() {
        for (action in listOf("stop","model","effort","access","rename","settle","snooze","wake","reopen",
            "organise","answer","older","queueEdit","approve","delete","compact"))
            assertFalse(deskAllows(action,false),action)
        for (action in listOf("send","queue","steer","new","task","draft","copy","share","attach","open","back","refresh"))
            assertTrue(deskAllows(action,false),action)
        for (action in listOf("send","queue","steer","stop","model","task"))
            assertTrue(deskAllows(action,true),action)
    }

    // What each turn waiting on the queue says, and what its menu holds.
    @Test fun everyWaitingTurnSaysItsOwnLine() {
        fun row(state:PendingState,note:String="desktop")=PendingTurn("t","Words",0,state,note)
        assertEquals("Waiting for desktop",pendingLine(row(PendingState.Waiting)))
        assertEquals("Sending…",pendingLine(row(PendingState.Sending)))
        assertEquals("desktop may have this already",pendingLine(row(PendingState.Unsure)))
        assertEquals("Not sent: That thread is closed.",pendingLine(row(PendingState.Failed,"That thread is closed.")))
        assertEquals("Not sent",pendingLine(row(PendingState.Failed,"")))
        assertEquals("Sent",pendingLine(row(PendingState.Sent,"")))
        assertEquals("1 file",pendingFiles(PendingTurn("t","",1,PendingState.Waiting,"desktop")))
        assertEquals("2 files",pendingFiles(PendingTurn("t","",2,PendingState.Waiting,"desktop")))
        assertEquals("desktop may have done this. Sending again could do it twice.",pendingDoubt(row(PendingState.Unsure)))
    }

    @Test fun aTurnsMenuHoldsOnlyWhatItCanStillDo() {
        fun row(state:PendingState)=PendingTurn("t","Words",1,state,"desktop")
        assertEquals(listOf("send","edit","copy","remove"),pendingOptions(row(PendingState.Waiting)))
        assertEquals(listOf("copy"),pendingOptions(row(PendingState.Sending)))
        assertEquals(listOf("again","copy","remove"),pendingOptions(row(PendingState.Unsure)))
        assertEquals(listOf("edit","again","copy","remove"),pendingOptions(row(PendingState.Failed)))
        assertEquals(listOf("copy"),pendingOptions(row(PendingState.Sent)))
        // Behind a turn that did not go, "Send now" would do nothing.
        assertEquals(listOf("edit","copy","remove"),pendingOptions(row(PendingState.Waiting).copy(held=true)))
        // A picture alone has no words to copy.
        assertEquals(listOf("send","edit","remove"),pendingOptions(row(PendingState.Waiting).copy(text="")))
        // A task has no composer to take its words back to.
        assertEquals(listOf("send","copy","remove"),pendingOptions(row(PendingState.Waiting),back=false))
    }

    @Test fun aThreadSaysHowMuchWaitsAndShoutsOnlyWhenSomethingFails() {
        fun row(state:PendingState)=PendingTurn("t","Words",0,state,"desktop")
        assertEquals("" to false,waitingLine(emptyList()))
        assertEquals("1 message waiting" to false,waitingLine(listOf(row(PendingState.Waiting))))
        assertEquals("3 messages waiting" to false,waitingLine(List(3) { row(PendingState.Waiting) }))
        assertEquals("Message not sent" to true,
            waitingLine(listOf(row(PendingState.Waiting),row(PendingState.Failed))))
    }

    @Test fun theSendButtonFollowsWhatTheComputerIsDoing() {
        assertEquals("send",sendVerb(false,false,0))
        assertEquals("send",sendVerb(false,true,0))
        assertEquals("queue",sendVerb(true,false,0))
        assertEquals("steer",sendVerb(true,true,0))
        // A picture is never queued or steered: the phone holds it until the turn ends.
        assertEquals("send",sendVerb(true,true,1))
        assertEquals("send",sendVerb(true,false,2))
        // With the computer quiet every kind of send waits, and the button shows it.
        assertEquals("later",sendLook("send",false))
        assertEquals("later",sendLook("steer",false))
        assertEquals("send",sendLook("send",true))
        // Its row does not spin either: nothing is on its way until the sender takes it.
        assertEquals(false,pendingRuns(PendingState.Waiting,true))
        assertEquals(true,pendingRuns(PendingState.Sending,false))
        assertEquals(true,pendingRuns(PendingState.Sent,true))
        assertEquals(false,pendingRuns(PendingState.Sent,false))
    }

    @Test fun aWaitingLineSaysWhatStopsItWhenThatIsKnown() {
        val turn=PendingTurn("1","Words",0,PendingState.Waiting,"desktop")
        assertEquals("Waiting for desktop",pendingLine(turn))
        assertEquals("Ryoni isn’t running on desktop.",pendingLine(turn.copy(wait="Ryoni isn’t running on desktop.")))
    }

    @Test fun takingWordsBackGoesBeforeWhatWasTypedSince() {
        assertEquals("Wait for the tests",givenBack("","Wait for the tests"))
        assertEquals("Wait for the tests",givenBack("  \n","Wait for the tests\n"))
        assertEquals("Wait for the tests\n\nAnd now this",givenBack("And now this","Wait for the tests"))
        assertEquals("And now this",givenBack("And now this",""))
    }

    // The page before the computer has ever answered still has its tabs and the one project the phone
    // can name on its own.
    @Test fun anEmptyPageStillNamesOneProjectAndNoWork() {
        val blank=emptyWorkIndex()
        assertEquals(emptyList<ThreadItem>(),blank.threads)
        assertEquals(emptyList<WorkItem>(),blank.tasks)
        assertEquals(listOf("local"),blank.projects.map { it.id })
        assertTrue(blank.projects.single().local)
        assertEquals("No project",blank.projects.single().name)
    }
}
