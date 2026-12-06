package com.example.screensolver

import android.accessibilityservice.AccessibilityService
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.*
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import kotlin.math.abs

class ScreenSolverAccessibilityService : AccessibilityService() {

    private lateinit var windowManager: WindowManager
    private var bubbleView: View? = null
    private var cardView: View? = null
    private var answerTextView: TextView? = null

    private val mainHandler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor()

    override fun onServiceConnected() {
        super.onServiceConnected()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        showFloatingBubble()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}

    override fun onInterrupt() {}

    override fun onDestroy() {
        super.onDestroy()
        removeOverlays()
        executor.shutdownNow()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun showFloatingBubble() {
        if (bubbleView != null) return

        val bubble = TextView(this).apply {
            text = "Solve"
            setTextColor(Color.WHITE)
            textSize = 14f
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(10), dp(16), dp(10))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#3B82F6"))
                cornerRadius = dp(24).toFloat()
            }
            elevation = dp(6).toFloat()
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(20)
            y = dp(200)
        }

        bubble.setOnTouchListener(object : View.OnTouchListener {
            private var initX = 0
            private var initY = 0
            private var touchX = 0f
            private var touchY = 0f
            private var moved = false

            override fun onTouch(v: View, event: MotionEvent): Boolean {
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> {
                        initX = params.x
                        initY = params.y
                        touchX = event.rawX
                        touchY = event.rawY
                        moved = false
                        return true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = (event.rawX - touchX).toInt()
                        val dy = (event.rawY - touchY).toInt()
                        if (abs(dx) > 10 || abs(dy) > 10) moved = true
                        params.x = initX + dx
                        params.y = initY + dy
                        windowManager.updateViewLayout(bubble, params)
                        return true
                    }
                    MotionEvent.ACTION_UP -> {
                        if (!moved) triggerSolve()
                        return true
                    }
                }
                return false
            }
        })

        bubbleView = bubble
        windowManager.addView(bubble, params)
    }

    private fun showAnswerCard(initialText: String) {
        if (cardView != null) {
            answerTextView?.text = initialText
            return
        }

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#F21E1E2E"))
                cornerRadius = dp(16).toFloat()
                setStroke(dp(1), Color.parseColor("#45475A"))
            }
            elevation = dp(10).toFloat()
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val headerTitle = TextView(this).apply {
            text = "Screen Solver"
            setTextColor(Color.parseColor("#89B4FA"))
            textSize = 14f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val copyBtn = TextView(this).apply {
            text = "Copy"
            setTextColor(Color.parseColor("#A6E3A1"))
            setPadding(dp(10), dp(4), dp(10), dp(4))
            setOnClickListener {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("Answer", answerTextView?.text ?: ""))
                Toast.makeText(this@ScreenSolverAccessibilityService, "Copied", Toast.LENGTH_SHORT).show()
            }
        }

        val closeBtn = TextView(this).apply {
            text = "✕"
            setTextColor(Color.parseColor("#F38BA8"))
            textSize = 16f
            setPadding(dp(10), dp(4), dp(6), dp(4))
            setOnClickListener { hideAnswerCard() }
        }

        header.addView(headerTitle)
        header.addView(copyBtn)
        header.addView(closeBtn)

        val bodyText = TextView(this).apply {
            text = initialText
            setTextColor(Color.parseColor("#CDD6F4"))
            textSize = 13f
            setPadding(0, dp(8), 0, 0)
        }
        answerTextView = bodyText

        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(240)
            )
            addView(bodyText)
        }

        container.addView(header)
        container.addView(scroll)

        val width = (resources.displayMetrics.widthPixels * 0.90).toInt()
        val params = WindowManager.LayoutParams(
            width,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dp(60)
        }

        cardView = container
        windowManager.addView(container, params)
    }

    private fun hideAnswerCard() {
        cardView?.let {
            try { windowManager.removeView(it) } catch (_: Exception) {}
        }
        cardView = null
        answerTextView = null
    }

    private fun removeOverlays() {
        bubbleView?.let {
            try { windowManager.removeView(it) } catch (_: Exception) {}
        }
        bubbleView = null
        hideAnswerCard()
    }

    private fun triggerSolve() {
        val prefs = getSharedPreferences("solver_prefs", Context.MODE_PRIVATE)
        val apiKey = prefs.getString("api_key", "")?.trim().orEmpty()
        val mode = prefs.getString("mode", "Step-by-Step") ?: "Step-by-Step"

        if (apiKey.isEmpty()) {
            showAnswerCard("No API key set. Open the Screen Solver app and save your Gemini API key first.")
            return
        }

        val screenText = extractVisibleScreenText()
        if (screenText.isBlank()) {
            showAnswerCard("No readable text found on screen.\n(If the question is inside an image or video, Accessibility cannot read it.)")
            return
        }

        showAnswerCard("Reading screen text...\nSolving with Gemini...")

        val instruction = when (mode) {
            "Quick Answer" -> "Identify the question in the Android screen text below and return ONLY the direct final answer (include the option letter if multiple choice)."
            "Code / Debug" -> "Examine the code or error in the Android screen text below. Identify the bug or solve the prompt concisely."
            else -> "Solve the question in the Android screen text below. Ignore unrelated navigation/UI labels. State the final answer first, then give a brief step-by-step explanation."
        }

        executor.execute {
            val result = callGemini(apiKey, "$instruction\n\n---\nSCREEN TEXT:\n$screenText")
            mainHandler.post { showAnswerCard(result) }
        }
    }

    private fun extractVisibleScreenText(): String {
        val collected = LinkedHashSet<String>()
        var totalChars = 0

        val appRoots = windows
            ?.filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
            ?.mapNotNull { it.root }
            ?.filter { it.packageName?.toString() != packageName }
            .orEmpty()

        val roots = if (appRoots.isNotEmpty()) {
            appRoots
        } else {
            listOfNotNull(rootInActiveWindow?.takeIf { it.packageName?.toString() != packageName })
        }

        fun walk(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > 30 || totalChars > 10000) return

            if (node.isVisibleToUser) {
                val t = node.text?.toString()?.trim()
                val d = node.contentDescription?.toString()?.trim()

                if (!t.isNullOrEmpty() && t.length > 1 && collected.add(t)) {
                    totalChars += t.length
                } else if (!d.isNullOrEmpty() && d.length > 1 && collected.add(d)) {
                    totalChars += d.length
                }
            }

            for (i in 0 until node.childCount) {
                if (totalChars > 10000) break
                walk(node.getChild(i), depth + 1)
            }
        }

        for (r in roots) {
            walk(r, 0)
        }

        return collected.joinToString("\n")
    }

    private fun callGemini(apiKey: String, promptText: String): String {
        return try {
            val url = URL("https://generativelanguage.googleapis.com/v1beta/interactions")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 15000
                readTimeout = 45000
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("x-goog-api-key", apiKey)
            }

            val body = JSONObject().apply {
                put("model", "gemini-4-hydrogen")
                put("input", promptText)
                put("store", false)
            }

            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }

            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val raw = stream?.bufferedReader()?.use { it.readText() }.orEmpty()

            if (code !in 200..299) {
                return "API Error ($code):\n$raw"
            }

            val json = JSONObject(raw)
            val outputs = json.optJSONArray("outputs")
            val sb = StringBuilder()
            if (outputs != null) {
                for (i in 0 until outputs.length()) {
                    val item = outputs.optJSONObject(i) ?: continue
                    if (item.optString("type") == "text") {
                        sb.append(item.optString("text"))
                    }
                }
            }
            sb.toString().ifBlank { "No text output returned." }
        } catch (e: Exception) {
            "Network/Parse Error:\n${e.message}"
        }
    }
}
