package com.cityofstars.uniapp.capture.push

import com.cityofstars.uniapp.capture.records.Record
import com.cityofstars.uniapp.capture.records.formatRecordTime
import com.cityofstars.uniapp.shared.GistCreateRequest
import org.json.JSONArray
import org.json.JSONObject

internal fun buildGistRequest(snapshot: List<Record>, pushedAt: Long, randomCode: Int): GistCreateRequest {
    require(randomCode in 0..9999)
    val timestamp = formatRecordTime(pushedAt, "yyyyMMdd-HHmmss")
    val code = randomCode.toString().padStart(4, '0')
    val filename = "svcap-$timestamp-$code.json"
    val items = JSONArray()
    snapshot.forEach { record ->
        val item = JSONObject()
            .put("sentence", record.sentence)
            .put("sourcePackage", record.sourcePackage)
            .put("capturedAt", record.capturedAt)
        if (record.sourceLabel.isNotBlank()) item.put("sourceLabel", record.sourceLabel)
        items.put(item)
    }
    val payload = JSONObject()
        .put("schema", 1)
        .put("pushedAt", pushedAt)
        .put("items", items)
    return GistCreateRequest(
        files = mapOf(filename to payload.toString()),
        description = "SentenceVocab capture batch",
        public = false,
    )
}
