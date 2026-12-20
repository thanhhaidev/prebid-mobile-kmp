package org.prebid.kmp.demo

import android.app.Activity
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.Spinner
import android.widget.TextView
import org.prebid.mobile.InitializationStatus
import org.prebid.mobile.PrebidMobile

/**
 * The example list, like the main screen of Prebid's demo apps: filter by integration kind and ad format, search by
 * name, tap an example to open it.
 */
class MainActivity : Activity() {
    private val app get() = application as DemoApplication
    private var kind: IntegrationKind? = null
    private var format: AdFormat? = null
    private var query = ""
    private val shown = mutableListOf<Example>()
    private lateinit var adapter: ExampleAdapter
    private lateinit var status: TextView
    private lateinit var empty: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "Prebid KMP Demo"
        actionBar?.subtitle = "Prebid Mobile KMP ${PrebidMobile.sdkVersion} · Prebid ${PrebidMobile.prebidMobileVersion}"
        kind = app.settings.lastKind?.let { name -> IntegrationKind.entries.firstOrNull { it.name == name } }
        format = app.settings.lastFormat?.let { name -> AdFormat.entries.firstOrNull { it.name == name } }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Palette.BACKGROUND)
            padForSystemBars(dp(12), dp(8), dp(12), 0)
        }
        status = TextView(this).apply {
            textSize = 12f
            setTextColor(Palette.SECONDARY)
            setPadding(dp(4), dp(4), dp(4), dp(8))
            text = "Prebid Server: initializing…"
        }
        root.addView(status)

        val filters = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        filters.addView(spinner(listOf("All integrations") + IntegrationKind.entries.map { it.title }, kind?.let { it.ordinal + 1 } ?: 0) {
            kind = if (it == 0) null else IntegrationKind.entries[it - 1]
            app.settings.lastKind = kind?.name
            refresh()
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) })
        filters.addView(spinner(listOf("All formats") + AdFormat.entries.map { it.title }, format?.let { it.ordinal + 1 } ?: 0) {
            format = if (it == 0) null else AdFormat.entries[it - 1]
            app.settings.lastFormat = format?.name
            refresh()
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(filters)

        val search = EditText(this).apply {
            hint = "Search examples"
            isSingleLine = true
            textSize = 15f
            background = rounded(Palette.CARD, dp(10).toFloat(), Palette.DIVIDER, dp(1))
            setPadding(dp(12), dp(10), dp(12), dp(10))
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    query = s?.toString().orEmpty().trim()
                    refresh()
                }
            })
        }
        root.addView(search, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(8)
            bottomMargin = dp(4)
        })

        empty = TextView(this).apply {
            text = "No examples match."
            gravity = Gravity.CENTER
            setTextColor(Palette.SECONDARY)
            setPadding(0, dp(32), 0, 0)
            visibility = View.GONE
        }
        root.addView(empty)

        adapter = ExampleAdapter()
        val list = ListView(this).apply {
            divider = null
            dividerHeight = dp(8)
            clipToPadding = false
            setPadding(0, dp(8), 0, dp(16))
            adapter = this@MainActivity.adapter
            setOnItemClickListener { _, _, position, _ ->
                val example = shown[position]
                startActivity(Intent(this@MainActivity, ExampleActivity::class.java)
                    .putExtra(ExampleActivity.EXTRA_INDEX, Catalog.examples.indexOf(example)))
            }
        }
        root.addView(list, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        refresh()

        app.onPrebidStatus { runOnUiThread { showStatus(it) } }
    }

    private fun showStatus(result: InitializationStatus) {
        val ok = result == InitializationStatus.SUCCEEDED
        status.text = "Prebid Server: ${if (ok) "ready" else result.name.lowercase().replace('_', ' ')} · ${Catalog.examples.size} examples"
        status.setTextColor(if (ok) Palette.SUCCESS else Palette.ERROR)
    }

    private fun spinner(items: List<String>, selected: Int, onSelect: (Int) -> Unit) = Spinner(this).apply {
        adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_item, items).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
        background = rounded(Palette.CARD, dp(10).toFloat(), Palette.DIVIDER, dp(1))
        setSelection(selected)
        // The spinner may or may not report its initial selection; it equals the saved one, so handling it is harmless.
        onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) = onSelect(position)
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
    }

    private fun refresh() {
        shown.clear()
        shown += Catalog.examples.filter {
            (kind == null || it.kind == kind) && (format == null || it.format == format) &&
                (query.isEmpty() || it.title.contains(query, ignoreCase = true) || it.details.contains(query, ignoreCase = true))
        }
        empty.visibility = if (shown.isEmpty()) View.VISIBLE else View.GONE
        adapter.notifyDataSetChanged()
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menu.add(0, MENU_SETTINGS, 0, "Settings").setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId != MENU_SETTINGS) return super.onOptionsItemSelected(item)
        startActivity(Intent(this, SettingsActivity::class.java))
        return true
    }

    private inner class ExampleAdapter : BaseAdapter() {
        override fun getCount() = shown.size
        override fun getItem(position: Int) = shown[position]
        override fun getItemId(position: Int) = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val example = shown[position]
            val row = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), dp(12), dp(14), dp(12))
                card()
            }
            val chips = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.HORIZONTAL }
            chips.addView(chip(example.kind.title, example.kind.color))
            chips.addView(chip(example.format.title, Palette.SECONDARY), LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(6) })
            row.addView(chips)
            row.addView(TextView(this@MainActivity).apply {
                text = example.title
                textSize = 15f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(Palette.TEXT)
                setPadding(0, dp(6), 0, dp(2))
            })
            row.addView(TextView(this@MainActivity).apply {
                text = example.details
                textSize = 13f
                setTextColor(Palette.SECONDARY)
            })
            return row
        }
    }

    private companion object {
        const val MENU_SETTINGS = 1
    }
}
