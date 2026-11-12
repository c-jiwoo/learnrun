package com.learnrun.core.domain.records

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class ComparisonTargetCatalogTest {
    @Test fun `CATALOG_18 keeps the scene order distances and version shared with the server`() {
        assertEquals("2026-11-11", ComparisonTargetCatalog.version)
        assertEquals(
            listOf(
                "EIFFEL_TOWER" to 330.0,
                "HALLASAN" to 1_950.0,
                "EVEREST" to 8_850.0,
                "MARIANA_TRENCH" to 10_994.0,
                "PANAMA_CANAL" to 82_000.0,
                "LONGEST_BRIDGE" to 164_800.0,
                "JEJU_OLLE" to 437_000.0,
                "CAMINO_DE_SANTIAGO" to 800_000.0,
                "SAHARA_CROSSING" to 1_800_000.0,
                "USA_CROSSING" to 3_940_000.0,
                "KOREA_COASTLINE" to 4_544_000.0,
                "EARTH_CORE" to 6_371_000.0,
                "GREAT_WALL" to 8_852_000.0,
                "TRANS_SIBERIAN" to 9_289_000.0,
                "POLE_TO_POLE" to 20_004_000.0,
                "GEO_SATELLITE" to 35_786_000.0,
                "EARTH_LAP" to 40_075_000.0,
                "MOON" to 384_400_000.0,
            ),
            ComparisonTargetCatalog.targets.map { it.key to it.distanceMeters },
        )
    }

    @Test fun `removed draft targets are no longer in the catalog`() {
        listOf("LOTTE_WORLD_TOWER", "HALF_MARATHON", "FULL_MARATHON", "SEOUL_DULLE_GIL", "SEOUL_DAEJEON", "SEOUL_BUSAN", "HAN_RIVER")
            .forEach { assertNull(ComparisonTargetCatalog.find(it), it) }
    }
}
