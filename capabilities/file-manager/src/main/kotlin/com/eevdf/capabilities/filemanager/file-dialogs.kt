package com.eevdf.capabilities.filemanager

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.text.InputType
import android.util.TypedValue
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.annotation.DimenRes
import androidx.appcompat.app.AlertDialog
import com.eevdf.capabilities.designsystem.R as DesignSystemR
import java.io.File
import java.io.IOException

/** The file manager's small dialogs and viewers. No state: each takes the Activity to show itself in. */
object FileDialogs {

    /** A size from the design system's dimens.xml, in pixels. No size is typed into this capability's code. */
    fun px(activity: Activity, @DimenRes id: Int): Int = activity.resources.getDimensionPixelSize(id)

    /** Gives [view] the text size of the dimen [id] (a sp value, read in pixels so it follows the user's font scale). */
    fun size(view: TextView, @DimenRes id: Int) {
        view.setTextSize(TypedValue.COMPLEX_UNIT_PX, view.resources.getDimension(id))
    }

    /**
     * Asks for one line of text. The dialog stays open, with the message under the field, until [validate] accepts it
     * (it returns the problem, or null when the text is fine); then [onOk] gets the text. [selectStem] selects only the
     * part of the name before the extension, as a rename should.
     */
    fun prompt(
        activity: Activity,
        title: String,
        initial: String,
        hint: String,
        confirm: String,
        selectStem: Boolean,
        validate: (String) -> String?,
        onOk: (String) -> Unit,
    ) {
        val edit = EditText(activity).apply {
            setText(initial)
            this.hint = hint
            setSingleLine()
            inputType = InputType.TYPE_CLASS_TEXT
        }
        val box = FrameLayout(activity).apply {
            setPadding(px(activity, DesignSystemR.dimen.app_fm_dialog_pad), px(activity, DesignSystemR.dimen.app_spacing_md), px(activity, DesignSystemR.dimen.app_fm_dialog_pad), 0)
            addView(edit, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        val dialog = AlertDialog.Builder(activity)
            .setTitle(title)
            .setView(box)
            .setPositiveButton(confirm, null)
            .setNegativeButton("Cancel", null)
            .create()
        dialog.setOnShowListener {
            edit.requestFocus()
            val dot = initial.lastIndexOf('.')
            if (selectStem && dot > 0) edit.setSelection(0, dot) else edit.selectAll()
            dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val text = edit.text.toString().trim()
                val problem = validate(text)
                if (problem != null) {
                    edit.error = problem
                } else {
                    dialog.dismiss()
                    onOk(text)
                }
            }
        }
        dialog.show()
    }

    /** "name already exists": Replace, Keep both or Skip (back = cancel the whole job), optionally for all. */
    fun conflict(activity: Activity, target: File, onAnswer: (Resolution) -> Unit) {
        val all = CheckBox(activity).apply { text = "Do this for all conflicts" }
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(activity, DesignSystemR.dimen.app_fm_dialog_pad), px(activity, DesignSystemR.dimen.app_spacing_sm), px(activity, DesignSystemR.dimen.app_fm_dialog_pad), 0)
            addView(all)
        }
        var answered = false
        fun answer(choice: Choice) {
            if (answered) return
            answered = true
            onAnswer(Resolution(choice, all.isChecked && choice != Choice.CANCEL))
        }
        AlertDialog.Builder(activity)
            .setTitle("“${target.name}” already exists")
            .setMessage("Where it is going: ${target.parent}")
            .setView(box)
            .setPositiveButton("Replace") { _, _ -> answer(Choice.REPLACE) }
            .setNeutralButton("Keep both") { _, _ -> answer(Choice.KEEP_BOTH) }
            .setNegativeButton("Skip") { _, _ -> answer(Choice.SKIP) }
            .setOnCancelListener { answer(Choice.CANCEL) }
            .show()
    }

    fun message(activity: Activity, title: String, body: String) {
        AlertDialog.Builder(activity).setTitle(title).setMessage(body).setPositiveButton("OK", null).show()
    }

    /** A scrollable, monospace body. */
    fun text(activity: Activity, title: String, body: String) {
        val view = TextView(activity).apply {
            text = body
            typeface = Typeface.MONOSPACE
            FileDialogs.size(this, DesignSystemR.dimen.app_text_size_sm)
            setTextIsSelectable(true)
            setPadding(px(activity, DesignSystemR.dimen.app_spacing_xl), px(activity, DesignSystemR.dimen.app_spacing_md), px(activity, DesignSystemR.dimen.app_spacing_xl), px(activity, DesignSystemR.dimen.app_spacing_md))
        }
        val scroll = ScrollView(activity).apply { addView(view) }
        AlertDialog.Builder(activity).setTitle(title).setView(scroll).setPositiveButton("Close", null).show()
    }

    fun image(activity: Activity, title: String, bitmap: Bitmap) {
        val view = ImageView(activity).apply {
            setImageBitmap(bitmap)
            adjustViewBounds = true
            scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding(px(activity, DesignSystemR.dimen.app_spacing_md), px(activity, DesignSystemR.dimen.app_spacing_md), px(activity, DesignSystemR.dimen.app_spacing_md), px(activity, DesignSystemR.dimen.app_spacing_md))
        }
        AlertDialog.Builder(activity).setTitle(title).setView(view).setPositiveButton("Close", null).show()
    }

    fun choose(activity: Activity, title: String, labels: List<String>, onPick: (Int) -> Unit) {
        AlertDialog.Builder(activity)
            .setTitle(title)
            .setItems(labels.toTypedArray()) { _, which -> onPick(which) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // ── Reading for the viewers (call from a worker thread) ───────────────────

    /** The first [max] bytes of [file] as text, with a note when it was cut. */
    fun readText(file: File, max: Int = 200 * 1024): String {
        val buffer = ByteArray(max)
        var filled = 0
        var more = false
        try {
            file.inputStream().use { input ->
                while (filled < max) {
                    val n = input.read(buffer, filled, max - filled)
                    if (n < 0) break
                    filled += n
                }
                more = filled == max && input.read() >= 0
            }
        } catch (e: IOException) {
            return "Could not read the file: ${e.message}"
        }
        val body = String(buffer, 0, filled, Charsets.UTF_8)
        return if (more) body + "\n\n… (the rest is not shown)" else body
    }

    /** [file] decoded no larger than about [maxDim] pixels on its long side, or null when it is not a readable image. */
    fun readImage(file: File, maxDim: Int = 2048): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > maxDim) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeFile(file.absolutePath, options)
    }
}
