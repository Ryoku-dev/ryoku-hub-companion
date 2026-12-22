package dev.ryoku.hub.link

import dev.ryoku.hub.firstPairOptions
import dev.ryoku.hub.pairingOrigin
import dev.ryoku.hub.ui.Page
import dev.ryoku.hub.ui.PhoneOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import javax.net.ssl.SSLPeerUnverifiedException

class LinkTest {
    private val pin = "ab".repeat(32)
    private val code = "_-" + "c".repeat(41)
    private val qr = "ryokuhub://pair?port=47618&code=$code&host=10.0.2.2&pin=$pin"

    @Test fun pairingViaTailscaleReturnsToTheRightWorkspaceWithoutResettingChoices() {
        assertEquals(Page.Ryoni,Page.Network.pairingOrigin(Page.Ryoni))
        assertEquals(Page.RyoTunes,Page.Network.pairingOrigin(Page.RyoTunes))
        assertEquals(Page.Home,Page.Network.pairingOrigin(Page.Welcome))
        assertEquals(null,Page.Network.pairingOrigin(Page.Pair))
        assertEquals(null,Page.Scan.pairingOrigin(Page.Pair))
    }

    @Test fun freshPairingUsesVisibleOptionsAndKnownComputersKeepTheirSettings() {
        val desktop = Peer("pc","Desk","10.0.2.2",47618,pin)
        val defaults = PhoneOptions()
        assertEquals(PhoneOptions(clipboard = true, alerts = true),desktop.firstPairOptions(emptyList(),defaults))
        val disabled = PhoneOptions(clipboard = false, alerts = false)
        assertEquals(disabled,desktop.firstPairOptions(emptyList(),disabled))
        val saved = listOf(desktop)
        assertEquals(null,desktop.copy(id = "renewed",host = "10.0.2.3").firstPairOptions(saved,defaults))
        assertEquals(null,desktop.firstPairOptions(saved,defaults))
    }

    @Test fun invitationPreservesIdentityAndAcceptsPastedWhitespace() {
        val invite = invitation("  $qr\n")
        assertEquals("10.0.2.2", invite.host)
        assertEquals(47618, invite.port)
        assertEquals(pin, invite.pin)
        assertEquals(code, invite.code)
    }

    @Test fun rejectAmbiguousOrIncompleteInvitations() {
        for (invalid in listOf(
            "$qr&host=10.0.0.8", "$qr#another", qr.replace("pair?", "pair/path?"),
            qr.replace("ryokuhub:", "https:"), qr.replace("47618", "65536"),
            qr.replace("10.0.2.2", "10.00.2.2"), qr.replace("10.0.2.2", "10.0.2.301"),
            qr.replace("10.0.2.2", "10.0.2.2@x"), qr.replace(pin, "abc"), qr.replace(code, "")
        )) assertThrows(LinkException::class.java) { invitation(invalid) }
    }

    @Test fun onlyApprovedAddressRangesSurvivePairing() {
        for (host in listOf("192.168.0.2","172.16.1.1","172.31.255.100","10.1.1.1"))
            assertEquals("lan", networkKind(invitation(qr.replace("10.0.2.2", host)).host))
        for (host in listOf("100.64.0.1","100.127.255.254"))
            assertEquals("tailscale", networkKind(invitation(qr.replace("10.0.2.2", host)).host))
        for (host in listOf("100.63.9.4","100.128.0.1","172.32.3.3","172.15.0.2","169.254.1.1","192.0.2.3","8.8.8.8","example.com"))
            assertThrows(LinkException::class.java) { invitation(qr.replace("10.0.2.2",host)) }
    }

    @Test fun preferConnectedRouteAndFilterDesktopAlternatives() {
        val routes = verifiedRoutes("100.91.0.2",listOf("10.0.1.2","10.0.1.2","8.8.8.8","127.0.0.1","100.91.0.2"))
        assertEquals(listOf("100.91.0.2","10.0.1.2"), routes)
    }

    @Test fun transportFailureTriesSavedRoutesInOrderAndStopsAtSuccess() = runBlocking {
        val hosts = listOf("10.0.1.2", "100.91.0.2", "10.0.2.2")
        val attempts = mutableListOf<String>()
        val (host, value) = readSavedRoutes(hosts) {
            attempts += it
            if (it == hosts.first()) throw ConnectException()
            "response"
        }
        assertEquals(hosts.take(2), attempts)
        assertEquals(hosts[1], host)
        assertEquals("response", value)
        assertEquals(listOf(hosts[1], hosts[0], hosts[2]), verifiedRoutes(host, hosts))
    }

    @Test fun refusalsFromTheDesktopNeverTryAnotherRoute() {
        val hosts = listOf("10.0.1.2", "100.91.0.2")
        for (failure in listOf(
            LinkException("Removed", 401), LinkException("Forbidden", 403), LinkException("Missing", 404),
            SecurityException("Access denied")
        )) {
            val attempts = mutableListOf<String>()
            val thrown = assertThrows(Exception::class.java) {
                runBlocking {
                    readSavedRoutes<Unit>(hosts) {
                        attempts += it
                        throw failure
                    }
                }
            }
            assertEquals(failure.javaClass, thrown.javaClass)
            assertEquals((failure as? LinkException)?.code, (thrown as? LinkException)?.code)
            assertEquals(hosts.take(1), attempts)
        }
    }

    @Test fun anotherDeviceOnTheSavedAddressDoesNotHideTheNextRoute() = runBlocking {
        val hosts = listOf("10.0.1.2", "100.91.0.2")
        for (failure in listOf(SSLPeerUnverifiedException("Wrong pin"), IOException("unexpected end of stream"))) {
            val (host, _) = readSavedRoutes(hosts) { if (it == hosts.first()) throw failure }
            assertEquals(hosts[1], host)
        }
        val thrown = assertThrows(SSLPeerUnverifiedException::class.java) {
            runBlocking { readSavedRoutes<Unit>(hosts) { throw SSLPeerUnverifiedException("Wrong pin") } }
        }
        assertEquals("Wrong pin", thrown.message)
    }

    @Test fun cancellationAfterTransportFailureStopsBeforeNextRoute() {
        val hosts = listOf("10.0.1.2", "100.91.0.2")
        val attempts = mutableListOf<String>()
        assertThrows(CancellationException::class.java) {
            runBlocking {
                readSavedRoutes<Unit>(hosts) {
                    attempts += it
                    currentCoroutineContext().cancel()
                    throw SocketTimeoutException()
                }
            }
        }
        assertEquals(hosts.take(1), attempts)
    }

    @Test fun clipboardLimitCountsUtf8Bytes() {
        val half = "é".repeat(MAX_CLIP / 2)
        checkClipboard(half)
        assertThrows(LinkException::class.java) { checkClipboard(half + "!") }
    }

    @Test fun filenamesCannotCarryPathsOrSpoofExtensions() {
        assertEquals("mix.flac", safeName("../old\\mix.flac"))
        assertEquals("image.exe", safeName("im\u0000age.\u202eexe"))
        assertEquals("Shared file", safeName(".."))
    }

    @Test fun downloadKitReadsOnlyItsOwnFileAndNeverAcknowledgesDeletion() {
        val key = "cd".repeat(16)
        assertEquals("kit/downloads/$key/file",DownloadSource.Kit.path(key))
        assertEquals(false,DownloadSource.Kit.acknowledge)
        assertEquals("files/$key",DownloadSource.Inbox.path(key))
        assertEquals(true,DownloadSource.Inbox.acknowledge)
        assertThrows(LinkException::class.java) { DownloadSource.Kit.path("../files") }
    }

    @Test fun sendingRequiresTheReviewedNameAndSize() {
        val reviewed = UploadInfo("song.flac",4000)
        reviewed.copy().validate(reviewed)
        assertThrows(LinkException::class.java) { reviewed.copy(name="archive.zip").validate(reviewed) }
        assertThrows(LinkException::class.java) { reviewed.copy(size=5000).validate(reviewed) }
        assertThrows(LinkException::class.java) { reviewed.copy(size=MAX_FILE+1).validate(null) }
        val unknown = reviewed.copy(size=-1)
        unknown.validate(unknown)
    }

    @Test fun streamedFileHasProgressEvenWhenProviderOmitsLength() {
        val source = ByteArray(200_000) { it.toByte() }
        val output = ByteArrayOutputStream()
        val progress = mutableListOf<Pair<Long, Long>>()
        transfer(source.inputStream(), output, -1L, {}) { done, total -> progress += done to total }
        assertArrayEquals(source, output.toByteArray())
        assertEquals(0L to -1L, progress.first())
        assertEquals(200_000L to 200_000L, progress.last())
    }

    @Test fun truncatedChangedAndOversizedFilesFail() {
        checkSize(MAX_FILE)
        assertThrows(LinkException::class.java) { checkSize(MAX_FILE + 1) }
        for (reported in listOf(1L, 3L)) {
            assertThrows(LinkException::class.java) {
                transfer(ByteArray(2).inputStream(), ByteArrayOutputStream(), reported, {}) { _, _ -> }
            }
        }
    }

    @Test fun cancellationStopsTransferBeforeWritingMore() {
        val output = ByteArrayOutputStream()
        assertThrows(CancellationException::class.java) {
            transfer(ByteArray(500_000).inputStream(), output, -1, {
                if (output.size() > 0) throw CancellationException()
            }) { _, _ -> }
        }
        assertEquals(65_536, output.size())
    }
}
