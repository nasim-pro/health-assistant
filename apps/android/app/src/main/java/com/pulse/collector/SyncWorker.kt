package com.pulse.collector

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val master = MasterKey.Builder(applicationContext).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        val prefs = EncryptedSharedPreferences.create(applicationContext, "pulse-settings", master, EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV, EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM)
        val endpoint = prefs.getString("api_url", "")?.trimEnd('/') ?: ""
        val token = validAccessToken(prefs) ?: return Result.retry()
        if (endpoint.isBlank()) return Result.failure()
        val dao = PulseDatabase.get(applicationContext).observations()
        val pending = dao.pending()
        if (pending.isEmpty()) return Result.success()
        return try {
            val body = JSONObject().put("observations", JSONArray().apply {
                pending.forEach { row -> put(JSONObject().put("id", row.id).put("type", row.type).put("startTime", row.startTime).also { obj -> row.endTime?.let { obj.put("endTime", it) }; obj.put("value", row.value).put("unit", row.unit).put("source", row.source) }) }
            }).toString()
            val conn = (URL("$endpoint/sync/observations").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"; connectTimeout = 15_000; readTimeout = 15_000; doOutput = true
                setRequestProperty("Authorization", "Bearer $token"); setRequestProperty("Content-Type", "application/json")
            }
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            if (conn.responseCode !in 200..299) return Result.retry()
            dao.markSynced(pending.map { it.id })
            Result.success()
        } catch (_: Exception) { Result.retry() }
    }

    private fun validAccessToken(prefs: android.content.SharedPreferences): String? {
        val current = prefs.getString("access_token", "") ?: ""
        if (current.isNotBlank() && prefs.getLong("token_expiry", 0L) > System.currentTimeMillis() + 60_000) return current
        val refresh = prefs.getString("refresh_token", "") ?: return current.ifBlank { null }
        val region = prefs.getString("region", "") ?: return null
        val clientId = prefs.getString("client_id", "") ?: return null
        return try {
            val body = JSONObject().put("AuthFlow", "REFRESH_TOKEN_AUTH").put("ClientId", clientId).put("AuthParameters", JSONObject().put("REFRESH_TOKEN", refresh)).toString()
            val conn = (URL("https://cognito-idp.$region.amazonaws.com/").openConnection() as HttpURLConnection).apply { requestMethod = "POST"; connectTimeout = 15_000; readTimeout = 15_000; doOutput = true; setRequestProperty("Content-Type", "application/x-amz-json-1.1"); setRequestProperty("X-Amz-Target", "AWSCognitoIdentityProviderService.InitiateAuth") }
            conn.outputStream.use { it.write(body.toByteArray()) }
            val result = JSONObject(conn.inputStream.bufferedReader().use { it.readText() }).getJSONObject("AuthenticationResult")
            val token = result.getString("AccessToken")
            prefs.edit().putString("access_token", token).putLong("token_expiry", System.currentTimeMillis() + result.getLong("ExpiresIn") * 1000).apply()
            token
        } catch (_: Exception) { null }
    }
}
