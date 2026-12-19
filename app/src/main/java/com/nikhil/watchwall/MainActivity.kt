package com.nikhil.watchwall

import android.app.Activity
import android.app.AlertDialog
import android.content.ContentValues
import android.content.Intent
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import kotlin.math.ceil
import kotlin.math.max

class MainActivity : Activity() {

    private data class Preset(val name: String, val w: Int, val h: Int, val round: Boolean)

    private val presets = mutableListOf(
        Preset("Round 360x360", 360, 360, true),
        Preset("Round 454x454", 454, 454, true),
        Preset("Round 466x466", 466, 466, true),
        Preset("Round 240x240", 240, 240, true),
        Preset("Square 240x240", 240, 240, false),
        Preset("Rect 240x280", 240, 280, false),
        Preset("Rect 320x385", 320, 385, false),
        Preset("Rect 368x448", 368, 448, false),
        Preset("Rect 280x456", 280, 456, false),
        Preset("Rect 410x502", 410, 502, false)
    )

    private lateinit var editor: EditorView
    private lateinit var presetSpinner: Spinner
    private lateinit var clockPanel: LinearLayout
    private lateinit var sizeBar: SeekBar
    private var lastPreset = 0

    private val REQ_PICK = 11

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        editor = EditorView(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF0E0E10.toInt())
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }

        // top row: preset + pick photo
        val top = row()
        presetSpinner = spinner(presets.map { it.name } + "Custom...") { i -> onPreset(i) }
        top.addView(presetSpinner, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        top.addView(button("Photo") { pickPhoto() })
        root.addView(top)

        root.addView(editor, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        // mode switch
        val group = RadioGroup(this).apply {
            orientation = RadioGroup.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val rbPhoto = RadioButton(this).apply { text = "Move photo"; id = View.generateViewId() }
        val rbClock = RadioButton(this).apply { text = "Move clock"; id = View.generateViewId() }
        group.addView(rbPhoto)
        group.addView(rbClock)
        group.check(rbPhoto.id)
        group.setOnCheckedChangeListener { _, id ->
            editor.clockMode = id == rbClock.id
            clockPanel.visibility = if (editor.clockMode) View.VISIBLE else View.GONE
        }
        root.addView(group)

        // clock panel
        clockPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        val r1 = row()
        r1.addView(spinner(listOf("Digital", "Stacked", "Analog")) { editor.clockStyle = it; editor.invalidate() },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        r1.addView(spinner(listOf("Bold", "Thin", "Serif", "Mono", "Condensed")) { editor.clockFont = it; editor.invalidate() },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        clockPanel.addView(r1)

        sizeBar = SeekBar(this).apply {
            max = 100
            progress = ((editor.clockSize - 0.08f) / 0.52f * 100).toInt()
            setOnSeekBarChangeListener(listener { p ->
                editor.clockSize = 0.08f + 0.52f * p / 100f
                editor.invalidate()
            })
        }
        editor.onClockSizeChanged = { s -> sizeBar.progress = ((s - 0.08f) / 0.52f * 100).toInt() }
        clockPanel.addView(labelled("Size", sizeBar))

        val alphaBar = SeekBar(this).apply {
            max = 255
            progress = 255
            setOnSeekBarChangeListener(listener { p ->
                editor.clockAlpha = max(30, p)
                editor.invalidate()
            })
        }
        clockPanel.addView(labelled("Opacity", alphaBar))

        val colors = listOf(
            Color.WHITE, Color.BLACK, 0xFFFFD54F.toInt(), 0xFFFF8A3D.toInt(),
            0xFF4DD0E1.toInt(), 0xFFF48FB1.toInt(), 0xFF81C784.toInt(), 0xFFEF5350.toInt()
        )
        val cr = row()
        for (col in colors) {
            val v = View(this)
            v.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(col)
                setStroke(dp(2), 0xFF666670.toInt())
            }
            v.setOnClickListener { editor.clockColor = col; editor.invalidate() }
            val lp = LinearLayout.LayoutParams(dp(30), dp(30))
            lp.setMargins(dp(5), dp(6), dp(5), dp(6))
            cr.addView(v, lp)
        }
        clockPanel.addView(cr)

        val cr2 = row()
        cr2.addView(check("Date", false) { editor.showDate = it; editor.invalidate() })
        cr2.addView(check("24h", true) { editor.use24 = it; editor.invalidate() })
        cr2.addView(check("Bake clock in image", false) { editor.bake = it })
        clockPanel.addView(cr2)
        val note = TextView(this).apply {
            text = "Baked clock shows a fixed time. Leave it off to export only the photo and use the dashed box to plan where your watch's own clock sits."
            textSize = 11f
            setTextColor(0xFF9A9AA2.toInt())
        }
        clockPanel.addView(note)
        root.addView(clockPanel)

        val bottom = row()
        bottom.addView(button("Save") { save(false) }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        bottom.addView(button("Send to watch app") { save(true) }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(bottom)

        setContentView(root)
        onPreset(0)
    }

    private fun row() = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    private fun button(t: String, click: () -> Unit) = Button(this).apply {
        text = t
        isAllCaps = false
        setOnClickListener { click() }
    }

    private fun check(t: String, init: Boolean, change: (Boolean) -> Unit) = CheckBox(this).apply {
        text = t
        isChecked = init
        setOnCheckedChangeListener { _, b -> change(b) }
    }

    private fun spinner(items: List<String>, sel: (Int) -> Unit): Spinner {
        val s = Spinner(this)
        val a = ArrayAdapter(this, android.R.layout.simple_spinner_item, items)
        a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        s.adapter = a
        s.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) = sel(pos)
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }
        return s
    }

    private fun listener(f: (Int) -> Unit) = object : SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
            if (fromUser) f(p)
        }
        override fun onStartTrackingTouch(s: SeekBar?) {}
        override fun onStopTrackingTouch(s: SeekBar?) {}
    }

    private fun labelled(label: String, bar: SeekBar): LinearLayout {
        val l = row()
        l.addView(TextView(this).apply { text = label; setTextColor(0xFFCCCCD2.toInt()); width = dp(64) })
        l.addView(bar, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        return l
    }

    private fun onPreset(i: Int) {
        if (i >= presets.size) {
            customDialog()
            return
        }
        lastPreset = i
        val p = presets[i]
        editor.outW = p.w
        editor.outH = p.h
        editor.round = p.round
        editor.resetPhoto()
    }

    private fun customDialog() {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(10), dp(20), 0) }
        val w = EditText(this).apply { hint = "Width (px)"; inputType = 2 }
        val h = EditText(this).apply { hint = "Height (px)"; inputType = 2 }
        val rd = CheckBox(this).apply { text = "Round watch" }
        box.addView(w); box.addView(h); box.addView(rd)
        AlertDialog.Builder(this)
            .setTitle("Custom watch size")
            .setView(box)
            .setPositiveButton("OK") { _, _ ->
                val ww = w.text.toString().toIntOrNull() ?: 0
                val hh = h.text.toString().toIntOrNull() ?: 0
                if (ww in 100..1000 && hh in 100..1000) {
                    presets.add(Preset("Custom ${ww}x$hh", ww, hh, rd.isChecked))
                    val names = presets.map { it.name } + "Custom..."
                    val a = ArrayAdapter(this, android.R.layout.simple_spinner_item, names)
                    a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
                    presetSpinner.adapter = a
                    presetSpinner.setSelection(presets.size - 1)
                } else {
                    Toast.makeText(this, "Use 100 to 1000 px", Toast.LENGTH_SHORT).show()
                    presetSpinner.setSelection(lastPreset)
                }
            }
            .setNegativeButton("Cancel") { _, _ -> presetSpinner.setSelection(lastPreset) }
            .setOnCancelListener { presetSpinner.setSelection(lastPreset) }
            .show()
    }

    @Suppress("DEPRECATION")
    private fun pickPhoto() {
        val i = Intent(Intent.ACTION_GET_CONTENT).apply {
            type = "image/*"
            addCategory(Intent.CATEGORY_OPENABLE)
        }
        startActivityForResult(i, REQ_PICK)
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_PICK && resultCode == RESULT_OK) {
            val uri: Uri = data?.data ?: return
            try {
                val src = ImageDecoder.createSource(contentResolver, uri)
                val bmp = ImageDecoder.decodeBitmap(src) { dec, info, _ ->
                    dec.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val m = max(info.size.width, info.size.height)
                    if (m > 2400) dec.setTargetSampleSize(ceil(m / 2400.0).toInt())
                }
                editor.photo = bmp
                editor.resetPhoto()
            } catch (e: Exception) {
                Toast.makeText(this, "Could not open photo", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun save(share: Boolean) {
        if (editor.photo == null) {
            Toast.makeText(this, "Pick a photo first", Toast.LENGTH_SHORT).show()
            return
        }
        val bmp = editor.exportBitmap()
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "WatchWall_${System.currentTimeMillis()}.png")
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/WatchWall")
        }
        val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        if (uri == null) {
            Toast.makeText(this, "Save failed", Toast.LENGTH_SHORT).show()
            return
        }
        contentResolver.openOutputStream(uri)?.use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        if (share) {
            val i = Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(i, "Open in your watch app"))
        } else {
            Toast.makeText(this, "Saved ${bmp.width}x${bmp.height} to Pictures/WatchWall", Toast.LENGTH_LONG).show()
        }
    }
}
