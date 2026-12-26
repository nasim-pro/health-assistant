package com.pulse.collector

import android.os.Bundle
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.health.connect.client.HealthConnectClient
import androidx.lifecycle.lifecycleScope
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit
import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONObject

class MainActivity : ComponentActivity() {
    private lateinit var apiUrl: EditText
    private lateinit var region: EditText
    private lateinit var clientId: EditText
    private lateinit var email: EditText
    private lateinit var password: EditText
    private lateinit var status: TextView
    private val permissionLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        lifecycleScope.launch {
            val granted = HealthConnectClient.getOrCreate(this@MainActivity).permissionController.getGrantedPermissions()
            if (granted.containsAll(HealthCollector.readPermissions)) {
                if (HealthCollector.backgroundPermission in granted) status.text = "Health access enabled. Background collection is scheduled."
                else status.text = "Health access enabled. Allow background reads in Health Connect for automatic collection."
                collectNow()
            } else status.text = "Grant heart rate, sleep, and step read access to collect readings."
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val master = MasterKey.Builder(this).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        val prefs = EncryptedSharedPreferences.create(this, "pulse-settings", master, EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV, EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM)
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(36, 42, 36, 24) }
        layout.addView(TextView(this).apply { text = "Pulse Collector"; textSize = 25f; setTextColor(0xff20282e.toInt()) })
        layout.addView(TextView(this).apply { text = "Health Connect readings are saved on this phone first. Sync runs when the network is available."; textSize = 14f; setPadding(0, 12, 0, 22) })
        apiUrl = EditText(this).apply { hint = "Backend API URL (https://…)"; setSingleLine(true); setText(prefs.getString("api_url", "")) }
        region = EditText(this).apply { hint = "AWS region (from deployment output)"; setSingleLine(true); setText(prefs.getString("region", "")) }
        clientId = EditText(this).apply { hint = "Cognito app client ID"; setSingleLine(true); setText(prefs.getString("client_id", "")) }
        email = EditText(this).apply { hint = "Cognito email"; setSingleLine(true); inputType = 33; setText(prefs.getString("email", "")) }
        password = EditText(this).apply { hint = "Cognito password"; setSingleLine(true); inputType = 129 }
        status = TextView(this).apply { text = "Not connected"; setPadding(0, 12, 0, 12) }
        fun button(label: String, action: () -> Unit) = Button(this).apply { text = label; setOnClickListener { action() }; layout.addView(this, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT) }
        layout.addView(apiUrl); layout.addView(region); layout.addView(clientId); layout.addView(email); layout.addView(password)
        button("Save backend connection") {
            prefs.edit().putString("api_url", apiUrl.text.toString().trim()).putString("region", region.text.toString().trim()).putString("client_id", clientId.text.toString().trim()).putString("email", email.text.toString().trim()).apply()
            scheduleSync(); scheduleOneTimeSync(); status.text = "Connection saved. Pending records will sync when online."
        }
        button("Sign in to Cognito") { signIn() }
        button("Allow Health Connect access") { requestHealthPermissions() }
        button("Collect now") { requestHealthPermissions() }
        button("Sync now") { scheduleOneTimeSync() }
        layout.addView(status)
        setContentView(layout)
        scheduleSync()
    }

    private fun requestHealthPermissions() {
        val provider = HealthConnectClient.getSdkStatus(this)
        if (provider != HealthConnectClient.SDK_AVAILABLE) { status.text = "Install or update Health Connect, then try again."; return }
        lifecycleScope.launch {
            val client = HealthConnectClient.getOrCreate(this@MainActivity)
            val granted = client.permissionController.getGrantedPermissions()
            val missing = HealthCollector.permissions - granted
            if (missing.isEmpty()) collectNow() else permissionLauncher.launch(missing.toTypedArray())
        }
    }

    private fun collectNow() {
        lifecycleScope.launch {
            try {
                val count = HealthCollector.collect(this@MainActivity)
                val pending = PulseDatabase.get(this@MainActivity).observations().pendingCount()
                status.text = "Read $count records. $pending are waiting to sync."
                scheduleOneTimeSync()
            } catch (error: Exception) { status.text = "Collection failed: ${error.message ?: "Health Connect unavailable"}" }
        }
    }

    private fun signIn() {
        val awsRegion = region.text.toString().trim()
        val appClientId = clientId.text.toString().trim()
        val userEmail = email.text.toString().trim()
        val userPassword = password.text.toString()
        val apiEndpoint = apiUrl.text.toString().trim()
        if (apiEndpoint.isBlank() || awsRegion.isBlank() || appClientId.isBlank() || userEmail.isBlank() || userPassword.isBlank()) { status.text = "Enter the API URL, AWS region, app client ID, email, and password."; return }
        status.text = "Signing in…"
        lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            try {
                val body = JSONObject().put("AuthFlow", "USER_PASSWORD_AUTH").put("ClientId", appClientId).put("AuthParameters", JSONObject().put("USERNAME", userEmail).put("PASSWORD", userPassword)).toString()
                val conn = (URL("https://cognito-idp.$awsRegion.amazonaws.com/").openConnection() as HttpURLConnection).apply { requestMethod = "POST"; connectTimeout = 15_000; readTimeout = 15_000; doOutput = true; setRequestProperty("Content-Type", "application/x-amz-json-1.1"); setRequestProperty("X-Amz-Target", "AWSCognitoIdentityProviderService.InitiateAuth") }
                conn.outputStream.use { it.write(body.toByteArray()) }
                val result = JSONObject(conn.inputStream.bufferedReader().use { it.readText() }).getJSONObject("AuthenticationResult")
                val master = MasterKey.Builder(this@MainActivity).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
                val prefs = EncryptedSharedPreferences.create(this@MainActivity, "pulse-settings", master, EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV, EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM)
                prefs.edit().putString("api_url", apiEndpoint).putString("region", awsRegion).putString("client_id", appClientId).putString("email", userEmail).putString("access_token", result.getString("AccessToken")).putString("refresh_token", result.getString("RefreshToken")).putLong("token_expiry", System.currentTimeMillis() + result.getLong("ExpiresIn") * 1000).apply()
                runOnUiThread { status.text = "Signed in. Connection tokens are stored encrypted on this phone." }
                scheduleSync()
                scheduleOneTimeSync()
            } catch (error: Exception) { runOnUiThread { status.text = "Sign-in failed: ${error.message ?: "check account and deployment outputs"}" } }
        }
    }

    private fun scheduleSync() {
        val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        val work = PeriodicWorkRequestBuilder<SyncWorker>(6, TimeUnit.HOURS).setConstraints(constraints).build()
        WorkManager.getInstance(this).enqueueUniquePeriodicWork("pulse-sync", ExistingPeriodicWorkPolicy.KEEP, work)
        val collection = PeriodicWorkRequestBuilder<CollectWorker>(6, TimeUnit.HOURS).build()
        WorkManager.getInstance(this).enqueueUniquePeriodicWork("pulse-collect", ExistingPeriodicWorkPolicy.KEEP, collection)
    }
    private fun scheduleOneTimeSync() {
        val work = OneTimeWorkRequestBuilder<SyncWorker>().setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
        WorkManager.getInstance(this).enqueueUniqueWork("pulse-sync-now", ExistingWorkPolicy.REPLACE, work)
    }
}
