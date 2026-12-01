package app.gamenative

import app.gamenative.SteamBootstrap.ProcessStatus
import org.junit.Assert.assertEquals
import org.junit.Test

// The bionic Steam host picks its connection to Steam at random and one choice can fail,
// so prepareApp starts it again when it does not log on.
class SteamBootstrapRetryTest {

    @Test
    fun a_ready_host_is_started_once() {
        var starts = 0
        val status = SteamBootstrap.startWithRetries(3) { starts++; ProcessStatus.Ready }
        assertEquals(ProcessStatus.Ready, status)
        assertEquals(1, starts)
    }

    @Test
    fun a_failed_logon_is_tried_again_until_it_is_ready() {
        val results = ArrayDeque(listOf(ProcessStatus.Failed("logon"), ProcessStatus.Closed, ProcessStatus.Ready))
        val retriedAfter = mutableListOf<Int>()
        val status = SteamBootstrap.startWithRetries(3, beforeRetry = { retriedAfter += it }) { results.removeFirst() }
        assertEquals(ProcessStatus.Ready, status)
        assertEquals(listOf(1, 2), retriedAfter)
    }

    @Test
    fun it_gives_up_after_the_last_attempt_and_returns_that_status() {
        var starts = 0
        val retriedAfter = mutableListOf<Int>()
        val status = SteamBootstrap.startWithRetries(3, beforeRetry = { retriedAfter += it }) {
            starts++
            ProcessStatus.Failed("logon $starts")
        }
        assertEquals(ProcessStatus.Failed("logon 3"), status)
        assertEquals(3, starts)
        assertEquals(listOf(1, 2), retriedAfter)
    }

    private val vdf = """
        |"InstallConfigStore"
        |{
        |	"Software"
        |	{
        |		"Valve"
        |		{
        |			"Steam"
        |			{
        |				"MTBF"		"1151869909"
        |				"RecentWebSocket443Failures"		"1796164186"
        |				"RecentWebSocketNon443Failures"		"1796164186,1796164186"
        |				"RecentUDPFailures"		""
        |				"CMWebSocket"
        |				{
        |					"cmp1-dfw1.steamserver.net:443"
        |					{
        |						"LastPingTimestamp"		"1796164186"
        |						"LastPingValue"		"100000"
        |					}
        |				}
        |				"ConnectCache"
        |				{
        |					"abc"		"def"
        |				}
        |			}
        |		}
        |	}
        |}
        |""".trimMargin()

    @Test
    fun the_connection_record_is_removed_and_the_rest_is_kept() {
        val cleaned = SteamBootstrap.withoutConnectionChoice(vdf)
        for (gone in listOf("RecentWebSocket443Failures", "RecentWebSocketNon443Failures", "CMWebSocket", "LastPingValue", "steamserver.net")) {
            assertEquals(gone, false, cleaned.contains(gone))
        }
        for (kept in listOf("\"MTBF\"\t\t\"1151869909\"", "RecentUDPFailures", "\"ConnectCache\"", "\"abc\"\t\t\"def\"")) {
            assertEquals(kept, true, cleaned.contains(kept))
        }
        assertEquals(cleaned.count { it == '{' }, cleaned.count { it == '}' })
        assertEquals(vdf.count { it == '{' } - 2, cleaned.count { it == '{' })
        assertEquals(true, cleaned.endsWith("}\n"))
    }

    @Test
    fun a_config_without_a_connection_record_is_unchanged() {
        val plain = SteamBootstrap.withoutConnectionChoice(vdf)
        assertEquals(plain, SteamBootstrap.withoutConnectionChoice(plain))
        assertEquals("", SteamBootstrap.withoutConnectionChoice(""))
    }
}
