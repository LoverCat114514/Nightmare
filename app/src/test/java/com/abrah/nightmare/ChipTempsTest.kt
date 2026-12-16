package com.abrah.nightmare

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * ⭐ GitHub #78: the S25's sensor names (the `thermal` harness op, 2026-11-04) sorted into CPU, GPU and NPU.
 *
 * ⚠ Pure — no Android, no Robolectric: [ChipTemps.groupOf] and [ChipTemps.celsius] are plain functions over strings,
 * so these run on any machine, including this phone.
 */
class ChipTempsTest {

    @Test
    fun theS25sZonesFallIntoTheirGroups() {
        assertEquals("cpu", ChipTemps.groupOf("cpu-0-3-1"))
        assertEquals("cpu", ChipTemps.groupOf("cpuss-1-0"))
        assertEquals("gpu", ChipTemps.groupOf("gpuss-5"))
        assertEquals("npu", ChipTemps.groupOf("nsphvx-0"))
        assertEquals("npu", ChipTemps.groupOf("nsphmx-3"))
        assertNull(ChipTemps.groupOf("battery"))
        assertNull(ChipTemps.groupOf("pm8550-bcl-lvl0"))
    }

    /**
     * ⭐⭐⭐ **A threshold is not a sensor** (GitHub #177, ShiroEirin's fix).
     *
     * ⚠⚠ The Lenovo TB323FU's `cpu-hw-trip-0` holds the 105 °C TRIP POINT — a constant, not a reading. It was read
     * as the CPU's temperature, so the phone looked like it was burning at 105 °C and the heat guard fired on a
     * perfectly cool chip.
     */
    @Test
    fun tripPointsAndCoolingZonesAreNotSensors() {
        assertNull(ChipTemps.groupOf("cpu-hw-trip-0"))
        assertNull(ChipTemps.groupOf("cpu-hw-trip-1"))
        assertNull(ChipTemps.groupOf("cpu-limit"))
        assertNull(ChipTemps.groupOf("cpu-cooling-device"))
        assertNull(ChipTemps.groupOf("gpu-virt-max"))
        assertNull(ChipTemps.groupOf("nsp-virt"))
        assertEquals("the type file ends in a newline", "cpu", ChipTemps.groupOf("cpu-1-0-0\n"))
    }

    @Test
    fun aSwitchedOffSensorIsNotAReading() {
        assertEquals(52.9f, ChipTemps.celsius("52900\n")!!, 0.01f)
        assertNull("mmw0 reads -273 when the modem is off", ChipTemps.celsius("-273000"))
        assertNull(ChipTemps.celsius("n/a"))
    }
}
