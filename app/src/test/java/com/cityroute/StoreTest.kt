package com.cityroute

import com.cityroute.core.*
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class StoreTest {
    @get:Rule val temp = TemporaryFolder()

    private fun at(metres: Int) = LatLon(43.0 + metres / 111320.0, -79.0)

    @Test fun beatsAreKeptSeparately() {
        val store = BeatStore(temp.root)
        for (id in listOf("a", "b")) {
            store.write(store.streets(id), "{}")
            store.write(store.job(id), """{"shifts":{"CAR":{"progress":40}}}""")
        }
        store.rename("a", "North side")
        assertEquals(setOf("a", "b"), store.list().map { it.id }.toSet())
        assertEquals("North side", store.list().first { it.id == "a" }.name)
        assertEquals(40, store.list().first().progress)
        store.delete("a")
        assertEquals(listOf("b"), store.list().map { it.id })
    }

    @Test fun firstVersionSaveIsMoved() {
        temp.newFile("streets.json").writeText("{}")
        temp.newFile("job.json").writeText("{}")
        val store = BeatStore(temp.root)
        store.migrate()
        store.migrate()
        assertEquals("My beat", store.list().single().name)
    }

    @Test fun trailBreaksOnPauseAndGapAndSurvivesSaving() {
        val trail = Trail()
        listOf(0, 2, 20, 40).forEach { trail.add(at(it)) }
        trail.cut()
        trail.add(at(60))
        trail.add(at(80))
        trail.add(at(900))
        assertEquals(listOf(3, 2, 1), trail.lines().map { it.size })
        val copy = Trail().also { it.load(JSONArray(trail.toJson().toString())) }
        assertEquals(trail.lines(), copy.lines())
        copy.load(JSONArray("[43.0,-79.0,43.001,-79.0]"))
        assertEquals(2, copy.lines().single().size)
    }
}
