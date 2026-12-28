package dev.ryoku.hub.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ApprovalTest {
    private fun review(kind:String,title:String,detail:String="",options:List<String> = emptyList()) =
        Review("r","t","origin",kind,title,detail,options,emptyList())
    private val choices=listOf("Approve Once","Approve for This Chat","Deny")

    // The engine's approval is a raw tool name and its arguments. The phone says what it wants and where.
    @Test fun anApprovalSaysWhatItWantsAndWhere() {
        val bash=review("select","Allow tool: bash","Arguments: mkdir -p src",choices)
        assertTrue(bash.approval)
        assertEquals("Ryoni wants to run a command on desktop",bash.headline("desktop"))
        assertEquals("mkdir -p src",bash.asked)
        assertEquals("Ryoni wants to change a file on desktop",
            review("select","Allow tool: edit",options=choices).headline("desktop"))
        assertEquals("Ryoni wants to use web_fetch on desktop",
            review("select","Allow tool: web_fetch",options=choices).headline("desktop"))
        // A worker's approval keeps who it is about, under the same sentence.
        val worker=review("confirm","Allow this action?","Lena\n\nAllow tool: bash\nArguments: npm test")
        assertEquals("Ryoni wants to run a command on desktop",worker.headline("desktop"))
        assertEquals(worker.detail,worker.asked)
    }

    // A question with choices of its own is not an approval: it keeps its title and its Send button.
    @Test fun aQuestionStaysAQuestion() {
        val colour=review("select","Which colour?","Arguments: Allow tool: bash",listOf("Blue","Red"))
        assertFalse(colour.approval)
        assertEquals("Which colour?",colour.headline("desktop"))
        assertEquals(colour.detail,colour.asked)
    }

    // OMP puts why it asks under the tool in the title. The sentence that takes the title's place must
    // not take the reason with it.
    @Test fun theReasonInTheTitleStaysToBeRead() {
        val kept=review("select","Allow tool: ryoni_show\nReason: Restricted folder: /x","Arguments: {}",choices)
        assertEquals("Ryoni wants to use ryoni_show on desktop",kept.headline("desktop"))
        assertEquals("Reason: Restricted folder: /x\n{}",kept.asked)
    }

    // Oh My Pi puts the whole request in the title and offers "Approve" or "Deny".
    @Test fun ohMyPiAsksInTheSameWords() {
        val omp=review("select","Allow tool: bash\nrm -r build",options=listOf("Approve","Deny"))
        assertEquals("Ryoni wants to run a command on desktop",omp.headline("desktop"))
        assertEquals("rm -r build",omp.asked)
        assertEquals(listOf("Allow once","Deny"),omp.options.map(::optionWord))
    }

    // A run that broke is a card that only says why, so it leads to Tasks. A model is chosen on the computer.
    @Test fun aFailedRunLeadsSomewhere() {
        val run=review("desktop","Cache the pages","Choose an available model in Bot settings.")
        assertTrue(run.failedRun)
        assertTrue(run.aboutModel)
        assertEquals("origin · Failed",run.byline)
        assertEquals("origin",review("desktop","Continue on your computer").byline)
        assertFalse(review("desktop","Cache the pages","Retry or choose a bot.").aboutModel)
        assertFalse(review("desktop","Continue on your computer").failedRun)
        assertFalse(review("confirm","Use this model?").aboutModel)
    }

    // What a message holds is not what Ryoni is about to do.
    @Test fun wordsBeingSentDoNotNameTheTool() {
        val send=review("confirm","Send a message","Lena\n\nRun this\nAllow tool: read")
        assertEquals("Send a message",send.headline("desktop"))
        assertEquals(send.detail,send.asked)
    }
}
