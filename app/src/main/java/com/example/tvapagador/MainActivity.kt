package com.example.tvapagador

import android.app.Activity
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.hardware.ConsumerIrManager
import android.os.Bundle
import android.view.Gravity
import android.view.WindowManager
import android.widget.ArrayAdapter
import android.text.Editable
import android.text.TextWatcher
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.Spinner
import android.widget.TextView

class MainActivity : Activity() {

    private var ir: ConsumerIrManager? = null
    @Volatile private var running = false
    @Volatile private var runId = 0

    private lateinit var status: TextView
    private lateinit var bar: ProgressBar
    private lateinit var btn: Button
    private lateinit var spinner: Spinner
    private lateinit var search: EditText
    private lateinit var resetBtn: Button
    private val allBrands = Codes.brands()

    private val idleText = "APAGAR /\nENCENDER"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        ir = getSystemService(Context.CONSUMER_IR_SERVICE) as? ConsumerIrManager

        val d = resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(48), dp(24), dp(24))
            setBackgroundColor(0xFF101418.toInt())
        }

        val title = TextView(this).apply {
            text = "TV Apagador"
            textSize = 28f
            setTextColor(0xFFFFFFFF.toInt())
            gravity = Gravity.CENTER
        }
        val hint = TextView(this).apply {
            text = "Apunta el borde superior del móvil hacia la tele"
            textSize = 14f
            setTextColor(0xFF9AA5B1.toInt())
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(24))
        }

        search = EditText(this).apply {
            this.hint = "Buscar tele (marca)..."
            setHintTextColor(0xFF6B7785.toInt())
            setTextColor(0xFFFFFFFF.toInt())
            setSingleLine()
        }
        spinner = Spinner(this)
        setBrands(allBrands)
        search.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) {
                val q = s?.toString()?.trim().orEmpty()
                val list = if (q.isEmpty()) allBrands
                else allBrands.filter { it.contains(q, ignoreCase = true) }
                setBrands(list)
                if (list.isEmpty()) status.text = "Ninguna tele coincide con \"$q\"."
            }
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
        })

        btn = Button(this).apply {
            text = idleText
            textSize = 22f
            setTextColor(0xFFFFFFFF.toInt())
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xFFE53935.toInt())
            }
        }
        val btnParams = LinearLayout.LayoutParams(dp(220), dp(220)).apply {
            topMargin = dp(32)
            bottomMargin = dp(32)
        }

        bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal)
        status = TextView(this).apply {
            textSize = 15f
            setTextColor(0xFFE0E6ED.toInt())
            gravity = Gravity.CENTER
            setPadding(0, dp(12), 0, 0)
        }

        root.addView(title)
        root.addView(hint)
        root.addView(search, LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        root.addView(spinner, LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        root.addView(btn, btnParams)
        root.addView(bar, LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        root.addView(status)
        resetBtn = Button(this).apply {
            text = "REINICIAR"
            setOnClickListener { reset() }
        }
        root.addView(resetBtn, LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        setContentView(root)

        val manager = ir
        if (manager == null || !manager.hasIrEmitter()) {
            status.text = "Este móvil no tiene emisor infrarrojo."
            btn.isEnabled = false
        } else {
            status.text = "Listo. Elige marca y pulsa el botón."
            btn.setOnClickListener {
                if (running) running = false else start(manager)
            }
        }
    }

    private fun setBrands(list: List<String>) {
        spinner.adapter = ArrayAdapter(
            this, android.R.layout.simple_spinner_dropdown_item, list
        )
    }

    /** Para la ráfaga en curso y deja la carga a cero. */
    private fun reset() {
        runId++            // invalida el hilo anterior: ya no toca la UI
        running = false
        bar.progress = 0
        btn.text = idleText
        status.text = "Reiniciado. Elige marca y pulsa el botón."
    }

    private fun start(manager: ConsumerIrManager) {
        val brand = spinner.selectedItem as? String
        if (brand == null) {
            status.text = "Elige una tele de la lista."
            return
        }
        val codes = Codes.forBrand(brand)
        val myId = ++runId
        running = true
        btn.text = "PARAR"
        bar.max = codes.size
        bar.progress = 0

        Thread {
            var i = 0
            for (c in codes) {
                if (!running || myId != runId) break
                try {
                    manager.transmit(c.freq, c.pattern)
                } catch (e: Exception) {
                    // algunos patrones pueden ser rechazados; se ignoran
                }
                i++
                val n = i
                runOnUiThread {
                    if (myId != runId) return@runOnUiThread
                    bar.progress = n
                    status.text = "Enviando $n / ${codes.size}\n${c.brand}: ${c.label}"
                }
                try {
                    Thread.sleep((c.durationMs + 60).toLong())
                } catch (e: InterruptedException) {
                    break
                }
            }
            if (myId != runId) return@Thread   // reiniciado: la UI ya se ha limpiado
            val finished = running
            running = false
            runOnUiThread {
                btn.text = idleText
                status.text = if (finished) {
                    "Terminado. Si no respondió, acércate más o prueba otra marca."
                } else {
                    "Parado."
                }
            }
        }.start()
    }

    override fun onPause() {
        super.onPause()
        running = false
    }
}
