// Copyright 2026 Munim, Inc. Licensed under the Apache License, Version 2.0 (Apache-2.0).
package com.munimtech.quakesphere

import com.munimtech.quakesphere.data.Catalog
import com.munimtech.quakesphere.data.QuakeCsv
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QuakeCsvTest {
    private val header =
        "time,latitude,longitude,depth,mag,magType,nst,gap,dmin,rms,net,id,updated,place,type," +
            "horizontalError,depthError,magError,magNst,status,locationSource,magSource"

    @Test
    fun parsesQuotedPlaceWithComma() {
        val csv = header + "\n" +
            "2011-03-11T05:46:24.120Z,38.297,142.373,29,9.1,mww,541,9.5,,1.16,us,official20110311054624120_30," +
            "2024-01-01T00:00:00.000Z,\"2011 Great Tohoku Earthquake, Japan\",earthquake,,,,,reviewed,us,official\n"
        val q = QuakeCsv.parse(csv)
        assertEquals(1, q.size)
        assertEquals("2011 Great Tohoku Earthquake, Japan", q[0].place)
        assertEquals(9.1, q[0].mag, 1e-9)
        assertEquals(29.0, q[0].depthKm, 1e-9)
        assertEquals(1299822384120L, q[0].timeMillis)
    }

    @Test
    fun skipsNonEarthquakesAndBadRows() {
        val csv = header + "\n" +
            "2020-01-01T00:00:00.000Z,10,20,5,6.1,mww,,,,,us,a1,,\"X\",earthquake,,,,,reviewed,us,us\n" +
            "2020-01-02T00:00:00.000Z,10,20,0,6.5,mww,,,,,us,a2,,\"Y\",nuclear explosion,,,,,reviewed,us,us\n" +
            "2020-01-03T00:00:00.000Z,10,20,5,,mww,,,,,us,a3,,\"Z\",earthquake,,,,,reviewed,us,us\n" +
            "not-a-time,10,20,5,6.0,mww,,,,,us,a4,,\"W\",earthquake,,,,,reviewed,us,us\n"
        val q = QuakeCsv.parse(csv)
        assertEquals(listOf("a1"), q.map { it.id })
    }

    @Test
    fun sortsByTimeAndClampsNegativeDepth() {
        val csv = header + "\n" +
            "2021-01-01T00:00:00.000Z,0,0,-1.5,6.0,mww,,,,,us,late,,\"\",earthquake,,,,,,,\n" +
            "2001-01-01T00:00:00.000Z,0,0,10,6.0,mww,,,,,us,early,,\"\",earthquake,,,,,,,\n"
        val q = QuakeCsv.parse(csv)
        assertEquals(listOf("early", "late"), q.map { it.id })
        assertEquals(0.0, q[1].depthKm, 0.0)
    }

    @Test
    fun handlesReorderedColumnsAndCrlf() {
        val csv = "id,mag,depth,longitude,latitude,time,place\r\n" +
            "b1,7.0,600,-178,-20,2018-08-19T00:19:40.670Z,\"Fiji \"\"deep\"\"\"\r\n"
        val q = QuakeCsv.parse(csv)
        assertEquals(1, q.size)
        assertEquals("Fiji \"deep\"", q[0].place)
        assertEquals(-178.0, q[0].lon, 0.0)
        assertTrue(q[0].depthKm > 599)
    }

    @Test
    fun stripsByteOrderMark() {
        val csv = "﻿time,latitude,longitude,depth,mag,id\n2020-01-01T00:00:00.000Z,1,2,3,6.0,bom1\n"
        assertEquals(listOf("bom1"), QuakeCsv.parse(csv).map { it.id })
    }

    @Test
    fun emptyInputGivesEmptyList() {
        assertTrue(QuakeCsv.parse("").isEmpty())
        assertTrue(QuakeCsv.parse("foo,bar\n1,2\n").isEmpty())
    }

    @Test
    fun catalogColumnsFollowTimeOrder() {
        val csv = "time,latitude,longitude,depth,mag,id\n" +
            "2010-01-01T00:00:00.000Z,1,2,30,7.1,b\n" +
            "2005-01-01T00:00:00.000Z,3,4,600,6.2,a\n"
        val c = Catalog(QuakeCsv.parse(csv), "t")
        assertEquals(listOf("a", "b"), c.quakes.map { it.id })
        assertArrayEquals(doubleArrayOf(6.2, 7.1), c.mags, 0.0)
        assertTrue(c.times[0] < c.times[1])
        assertEquals(c.times[0], c.startMillis)
        assertEquals(c.times[1], c.endMillis)
    }
}
