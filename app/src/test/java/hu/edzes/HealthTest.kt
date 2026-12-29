package hu.edzes

import androidx.health.connect.client.records.HeartRateVariabilityRmssdRecord
import androidx.health.connect.client.records.RestingHeartRateRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.testing.ExperimentalTestingApi
import androidx.health.connect.client.testing.FakeHealthConnectClient
import androidx.health.connect.client.testing.FakePermissionController
import androidx.health.connect.client.testing.stubs.stub
import hu.edzes.model.HealthState
import hu.edzes.model.Vital
import hu.edzes.sync.Hc
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.temporal.ChronoUnit

/** Az egészségadatok beolvasása a Google hivatalos teszt-kliensével. */
@OptIn(ExperimentalTestingApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class HealthTest {
    private fun read(client: FakeHealthConnectClient) = runBlocking { mutableListOf<HealthState>().also { Hc(client).health(it::add) } }

    @Test fun `tobb oldalnyi adat, egy hibas resz nem viszi el a tobbit`() {
        val now = Instant.now().truncatedTo(ChronoUnit.SECONDS)
        val wake = now.minusSeconds(3600)
        val bed = wake.minusSeconds(7 * 3600)
        val client = FakeHealthConnectClient()
        client.overrides.aggregateGroupByPeriod = stub { throw IllegalStateException("nincs meg") }
        runBlocking {
            client.insertRecords(listOf(
                SleepSessionRecord(startTime = bed, startZoneOffset = null, endTime = wake, endZoneOffset = null, metadata = Metadata.manualEntry(), stages = listOf(
                    SleepSessionRecord.Stage(bed, bed.plusSeconds(3600), SleepSessionRecord.STAGE_TYPE_DEEP),
                    SleepSessionRecord.Stage(bed.plusSeconds(3600), wake.minusSeconds(3600), SleepSessionRecord.STAGE_TYPE_LIGHT),
                    SleepSessionRecord.Stage(wake.minusSeconds(3600), wake, SleepSessionRecord.STAGE_TYPE_AWAKE),
                )),
                RestingHeartRateRecord(time = wake, zoneOffset = null, beatsPerMinute = 54, metadata = Metadata.manualEntry()),
            ))
            // Az óra éjszakánként sok HRV-mintát ír: egy oldalnál (1000) több legyen.
            client.insertRecords((0 until 2500).map { HeartRateVariabilityRmssdRecord(time = wake.minusSeconds(it * 5L), zoneOffset = null, heartRateVariabilityMillis = 60.0, metadata = Metadata.manualEntry()) })
        }
        val states = read(client)
        assertTrue(states.first().loading)
        val last = states.last()
        assertTrue(!last.loading)
        assertEquals(6 * 3600, last.health!!.nights.single().asleepS)
        assertEquals(54.0, last.health!!.vitals[Vital.RESTING_HR]!!.single().value, 0.0)
        assertEquals(60.0, last.health!!.vitals[Vital.HRV]!!.last().value, 0.001)
        assertEquals(listOf("Napi energia: nincs meg"), last.problems)
    }

    @Test fun `engedely nelkul nincs adat`() {
        val state = read(FakeHealthConnectClient(permissionController = FakePermissionController(grantAll = false))).single()
        assertNull(state.health)
        assertTrue(!state.loading)
    }
}
