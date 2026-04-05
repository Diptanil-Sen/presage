package com.meditwin.presage

import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.meditwin.presage.databinding.ActivityMainBinding
import com.presagetech.smartspectra.SmartSpectraSdk
import com.presage.physiology.proto.MetricsProto.MetricsBuffer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private val client = OkHttpClient()
    private var latestVitals = JSONObject()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // Configure SDK
        SmartSpectraSdk.getInstance().apply {
            setApiKey("1Yb3nMHJ6I3XmbM2Fas5d3NvQs9EizZu7ySfVwMu")
            setMetricsBufferObserver { metricsBuffer ->
                handleMetrics(metricsBuffer)
            }
        }

        // Try to hide the default white Presage result box
        binding.smartSpectraView.post {
            val childCount = binding.smartSpectraView.childCount
            for (i in 0 until childCount) {
                val child = binding.smartSpectraView.getChildAt(i)
                val name = child.javaClass.simpleName
                if (name.contains("Result", ignoreCase = true)
                    || name.contains("Text", ignoreCase = true)
                    || name.contains("Card", ignoreCase = true)
                    || name.contains("Rate", ignoreCase = true)
                    || name.contains("Output", ignoreCase = true)
                ) {
                    child.visibility = View.GONE
                }
            }
        }

        binding.btnSend.setOnClickListener {
            if (latestVitals.length() == 0) {
                Toast.makeText(
                    this,
                    "No vitals yet — complete a scan first",
                    Toast.LENGTH_SHORT
                ).show()
            } else {
                sendVitalsToFlask()
            }
        }
    }

    private fun handleMetrics(metrics: MetricsBuffer) {
        runOnUiThread {
            latestVitals = JSONObject()
            val vitalsText = StringBuilder()

            // Heart rate
            val pulseRate = metrics.pulse.strict.value
            if (pulseRate > 0) {
                latestVitals.put("heart_rate", pulseRate.toInt())
                vitalsText.appendLine("❤️  Heart Rate: ${pulseRate.toInt()} bpm")
            }

            // Breathing rate
            val breathingRate = metrics.breathing.strict.value
            if (breathingRate > 0) {
                latestVitals.put("breathing_rate", breathingRate.toInt())
                vitalsText.appendLine("🫁  Breathing Rate: ${breathingRate.toInt()} brpm")
            }

            // HRV confidence — clamped to 0-100
            if (metrics.pulse.rateList.isNotEmpty()) {
                val avgConfidence = metrics.pulse.rateList
                    .map { it.confidence }
                    .average()
                val hrvVal = (avgConfidence * 100).toInt().coerceIn(0, 100)
                latestVitals.put("hrv_confidence", hrvVal)
                vitalsText.appendLine("📊  HRV Confidence: $hrvVal%")
            }

            // Breathing amplitude
            if (metrics.breathing.amplitudeList.isNotEmpty()) {
                val avgAmplitude = metrics.breathing.amplitudeList
                    .map { it.value }
                    .average()
                val ampVal = avgAmplitude.toInt()
                latestVitals.put("breathing_amplitude", ampVal)
                vitalsText.appendLine("〰️  Breathing Amplitude: $ampVal")
            }

            // Apnea
            val apneaDetected = metrics.breathing.apneaList.any { it.detected }
            latestVitals.put("apnea_detected", apneaDetected)
            vitalsText.appendLine("😴  Apnea: ${if (apneaDetected) "Detected" else "None"}")

            if (latestVitals.length() > 0) {
                binding.tvVitals.text = vitalsText.toString().trim()
                binding.vitalsCard.visibility = View.VISIBLE
                binding.tvStatus.text = "✅ Scan complete — tap Send to MediTwin"
                binding.tvStatus.setTextColor(0xFF00F5A0.toInt())
                binding.btnSend.isEnabled = true
            } else {
                binding.vitalsCard.visibility = View.GONE
                binding.tvStatus.text = "⚠️ No readings — try again"
                binding.tvStatus.setTextColor(0xFFFF4D6D.toInt())
            }
        }
    }

    private fun sendVitalsToFlask() {
        val serverUrl = binding.etServerUrl.text.toString().trim()
            .ifEmpty { "http://192.168.47.196:5000" }
        val userId = binding.etUserId.text.toString().trim()
            .ifEmpty { "presage-user" }

        latestVitals.put("user_id", userId)

        val url = "$serverUrl/api/presage/vitals"
        val body = latestVitals.toString()
            .toRequestBody("application/json".toMediaType())

        binding.tvStatus.text = "⏳ Sending to MediTwin..."
        binding.tvStatus.setTextColor(0xFFFFD700.toInt())

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val request = Request.Builder()
                    .url(url)
                    .post(body)
                    .build()

                val response = client.newCall(request).execute()

                runOnUiThread {
                    if (response.isSuccessful) {
                        binding.tvStatus.text = "✅ Sent! Open MediTwin web app"
                        binding.tvStatus.setTextColor(0xFF00F5A0.toInt())
                        Toast.makeText(
                            this@MainActivity,
                            "Vitals sent to MediTwin!",
                            Toast.LENGTH_SHORT
                        ).show()
                    } else {
                        binding.tvStatus.text = "❌ Server error: ${response.code}"
                        binding.tvStatus.setTextColor(0xFFFF4D6D.toInt())
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    binding.tvStatus.text = "❌ Failed: ${e.message}"
                    binding.tvStatus.setTextColor(0xFFFF4D6D.toInt())
                }
            }
        }
    }
}