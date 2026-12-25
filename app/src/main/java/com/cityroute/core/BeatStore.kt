package com.cityroute.core

import org.json.JSONObject
import java.io.File

data class Beat(val id: String, val name: String, val progress: Int, val used: Long)

/** Saved beats, one folder each. */
class BeatStore(private val root: File) {
    private val beats = File(root, "beats")

    fun folder(id: String) = File(beats, id)
    fun streets(id: String) = File(folder(id), "streets.json")
    fun job(id: String) = File(folder(id), "job.json")
    fun freeTrail(id: String?) = if (id == null) File(root, "free.json") else File(folder(id), "free.json")

    /** Most recently used first. */
    fun list(vehicle: VehicleType = VehicleType.CAR): List<Beat> = beats.listFiles().orEmpty().mapNotNull { dir ->
        val job = job(dir.name)
        if (!job.exists() || !streets(dir.name).exists()) return@mapNotNull null
        val progress = runCatching {
            JSONObject(job.readText()).optJSONObject("shifts")?.optJSONObject(vehicle.name)?.optInt("progress") ?: 0
        }.getOrDefault(0)
        Beat(dir.name, name(dir.name), progress, job.lastModified())
    }.sortedByDescending { it.used }

    fun name(id: String) =
        File(folder(id), "name.txt").takeIf { it.exists() }?.readText()?.takeIf { it.isNotBlank() } ?: "Unnamed beat"

    fun rename(id: String, name: String) {
        folder(id).mkdirs()
        File(folder(id), "name.txt").writeText(name.trim())
    }

    fun delete(id: String) {
        folder(id).deleteRecursively()
    }

    /** Writes through a temporary file so a dead battery cannot leave half a save. */
    fun write(file: File, text: String) {
        file.parentFile?.mkdirs()
        val temp = File(file.path + ".tmp")
        temp.writeText(text)
        temp.renameTo(file)
    }

    /** Moves the single beat saved by the first version into the list. */
    fun migrate() {
        val streets = File(root, "streets.json")
        val job = File(root, "job.json")
        if (!streets.exists() || !job.exists()) return
        folder("1").mkdirs()
        streets.renameTo(streets("1"))
        job.renameTo(job("1"))
        rename("1", "My beat")
    }
}
