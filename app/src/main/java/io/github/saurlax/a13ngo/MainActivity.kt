package io.github.saurlax.a13ngo

import android.app.Activity
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.IOException
import java.util.concurrent.Executors

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val padding = (24 * resources.displayMetrics.density).toInt()
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padding, padding, padding, padding)
        }
        panel.addView(TextView(this).apply {
            setText(R.string.app_name)
            textSize = 32f
            setTypeface(typeface, Typeface.BOLD)
        })
        panel.addView(TextView(this).apply {
            text = getString(R.string.runtime, Build.VERSION.SDK_INT, applicationInfo.targetSdkVersion)
            setPadding(0, padding / 2, 0, padding)
        })
        val output = TextView(this).apply {
            typeface = Typeface.MONOSPACE
            setTextIsSelectable(true)
            setPadding(0, padding, 0, 0)
        }
        val run = Button(this).apply { setText(R.string.run_probe) }
        panel.addView(run)
        panel.addView(output)
        setContentView(ScrollView(this).apply { addView(panel) })
        run.setOnClickListener {
            run.isEnabled = false
            output.setText(R.string.starting)
            worker.execute {
                val result = try {
                    "PASS\n" + RuntimeProbe(applicationContext).run()
                } catch (error: IOException) {
                    "FAIL\n${error.message}"
                }
                Log.i("A13nProbe", result)
                runOnUiThread {
                    output.text = result
                    run.isEnabled = true
                }
            }
        }
        run.performClick()
    }

    private companion object {
        val worker = Executors.newSingleThreadExecutor()
    }
}
