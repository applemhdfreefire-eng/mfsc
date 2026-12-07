package com.fatema.billpad

import android.app.AlertDialog
import android.app.Activity
import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.print.PrintAttributes
import android.print.PrintManager
import android.text.InputType
import android.text.Editable
import android.text.TextWatcher
import android.widget.ImageView
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.ArrayAdapter
import android.widget.AutoCompleteTextView
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.app.DatePickerDialog
import android.widget.FrameLayout
import android.view.Gravity
import java.text.SimpleDateFormat
import java.text.ParsePosition
import java.util.Calendar
import java.util.Date
import java.util.Locale

class MainActivity : Activity() {
    private lateinit var store: DocumentStore
    private val unitOptions = arrayOf("Pcs", "Set", "Ltr", "Dzn", "Kg")
    private val session by lazy { getSharedPreferences("fatema_native", Context.MODE_PRIVATE) }
    private var pendingDownload: Pair<BillDocument, Boolean>? = null
    private var pendingDownloadNotification: PdfGenerator.SavedPdf? = null
    private var navigationDrawer: View? = null
    private var navigationScrim: View? = null
    private var screenBackAction: (() -> Unit)? = null
    private val downloadNotificationChannelId = "pdf_downloads"
    private val requestBackupExport = 701
    private val requestBackupRestore = 702

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = DocumentStore(this)
        applySystemBarInsets()
        window.statusBarColor = Color.rgb(23, 62, 88)
        window.navigationBarColor = Color.rgb(32, 63, 86)
        if (!store.accountExists()) showSetup()
        else if (!session.getBoolean("authenticated", false)) showLogin()
        else showHome("bill")
    }

    private fun applySystemBarInsets() {
        val content = findViewById<View>(android.R.id.content)
        val left = content.paddingLeft
        val top = content.paddingTop
        val right = content.paddingRight
        val bottom = content.paddingBottom
        content.setOnApplyWindowInsetsListener { view, insets ->
            val systemInsets = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val bars = insets.getInsets(
                    WindowInsets.Type.systemBars() or
                        WindowInsets.Type.displayCutout() or
                        WindowInsets.Type.systemGestures()
                )
                intArrayOf(bars.left, bars.top, bars.right, bars.bottom)
            } else {
                @Suppress("DEPRECATION")
                intArrayOf(
                    insets.systemWindowInsetLeft,
                    insets.systemWindowInsetTop,
                    insets.systemWindowInsetRight,
                    insets.systemWindowInsetBottom
                )
            }
            view.setPadding(
                left + systemInsets[0],
                top + systemInsets[1],
                right + systemInsets[2],
                bottom + systemInsets[3]
            )
            insets
        }
    }

    private fun showScreen(view: View) {
        setContentView(view)
        findViewById<View>(android.R.id.content).requestApplyInsets()
    }

    @Deprecated("Use the OnBackPressedDispatcher API when migrating to AndroidX")
    override fun onBackPressed() {
        if (navigationDrawer?.visibility == View.VISIBLE) {
            closeNavigationDrawer()
            return
        }
        val backAction = screenBackAction
        if (backAction != null) backAction() else super.onBackPressed()
    }

    @Deprecated("Use Activity Result APIs when migrating to AndroidX")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data ?: return
        if (resultCode != RESULT_OK) return
        try {
            when (requestCode) {
                requestBackupExport -> {
                    store.exportTo(uri)
                    showToast("SQLite backup saved successfully.")
                }
                requestBackupRestore -> {
                    store.restoreFrom(uri)
                    session.edit().putBoolean("authenticated", false).apply()
                    showLogin()
                    showToast("Backup restored. Sign in with the restored account.")
                }
            }
        } catch (error: Exception) {
            showToast(error.localizedMessage ?: "The SQLite backup operation failed.", true)
        }
    }

    private fun showToast(message: String, isError: Boolean = false) {
        val container = findViewById<ViewGroup>(android.R.id.content) ?: return
        val toast = TextView(this).apply {
            text = message
            textSize = 13f
            setTextColor(Color.WHITE)
            setPadding(dp(16), dp(12), dp(16), dp(12))
            background = rounded(if (isError) 0xff9a4037.toInt() else 0xff176b58.toInt(), Color.TRANSPARENT, 12)
            elevation = dp(8).toFloat()
            alpha = 0f
            maxWidth = dp(340)
        }
        val params = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.END
        ).apply {
            setMargins(dp(16), dp(16), dp(16), dp(22))
        }
        container.addView(toast, params)
        toast.animate().alpha(1f).setDuration(180).start()
        toast.postDelayed({
            toast.animate().alpha(0f).setDuration(180).withEndAction {
                (toast.parent as? ViewGroup)?.removeView(toast)
            }.start()
        }, 3200)
    }

    private fun header(title: String, backAction: (() -> Unit)? = null): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = android.view.Gravity.CENTER_VERTICAL
        setPadding(dp(12), dp(10), dp(12), dp(10))
        background = GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(Color.rgb(23, 62, 88), Color.rgb(23, 107, 119), Color.rgb(11, 155, 148))
        )
        addView(TextView(context).apply {
            text = if (backAction == null) "☰" else "‹"
            textSize = if (backAction == null) 21f else 30f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = rounded(Color.TRANSPARENT, 0x66ffffff, 22)
            contentDescription = if (backAction == null) "Open navigation menu" else "Go back"
            setOnClickListener {
                if (backAction == null) openNavigationDrawer() else backAction.invoke()
            }
        }, LinearLayout.LayoutParams(dp(42), dp(42)).apply { marginEnd = dp(8) })
        addView(ImageView(context).apply {
            setImageResource(R.drawable.mfsc_logo)
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = "MFSC logo"
        }, LinearLayout.LayoutParams(dp(82), dp(27)).apply {
            marginEnd = dp(8)
        })
        val titleGroup = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextView(context).apply {
                text = title
                textSize = 15f
                setTextColor(Color.WHITE)
                setTypeface(typeface, android.graphics.Typeface.BOLD)
            })
            addView(TextView(context).apply {
                text = "Bill & quotation manager"
                textSize = 10f
                setTextColor(Color.rgb(201, 230, 232))
                setPadding(0, dp(2), 0, 0)
            })
        }
        addView(titleGroup, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(TextView(context).apply {
            text = "৳ BDT"
            textSize = 11f
            setTextColor(Color.WHITE)
            setPadding(dp(7), dp(6), dp(7), dp(6))
            background = rounded(Color.TRANSPARENT, 0x66ffffff, 6)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            marginStart = dp(6)
        })
    }

    private fun page(content: View): ScrollView = ScrollView(this).apply {
        setBackgroundColor(Color.rgb(243, 245, 248))
        isFillViewport = true
        addView(content)
    }

    private fun openNavigationDrawer() {
        val drawer = navigationDrawer ?: return
        val scrim = navigationScrim ?: return
        drawer.visibility = View.VISIBLE
        scrim.visibility = View.VISIBLE
        drawer.translationX = -drawer.width.toFloat()
        scrim.alpha = 0f
        drawer.animate().translationX(0f).setDuration(220).start()
        scrim.animate().alpha(.48f).setDuration(220).start()
    }

    private fun closeNavigationDrawer() {
        val drawer = navigationDrawer ?: return
        val scrim = navigationScrim ?: return
        drawer.animate().translationX(-drawer.width.toFloat()).setDuration(180).withEndAction {
            drawer.visibility = View.GONE
        }.start()
        scrim.animate().alpha(0f).setDuration(180).withEndAction {
            scrim.visibility = View.GONE
        }.start()
    }

    private fun withNavigationDrawer(content: View, selectedType: String): FrameLayout {
        val frame = FrameLayout(this)
        frame.addView(content, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ))

        val scrim = View(this).apply {
            setBackgroundColor(Color.BLACK)
            alpha = 0f
            visibility = View.GONE
            setOnClickListener { closeNavigationDrawer() }
        }
        frame.addView(scrim, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ))

        val drawer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(28), dp(18), dp(18))
            background = rounded(Color.WHITE, 0xffe5eaf0.toInt(), 0)
            elevation = dp(12).toFloat()
            visibility = View.INVISIBLE
        }
        val brand = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(18))
        }
        brand.addView(ImageView(this).apply {
            setImageResource(R.drawable.mfsc_logo)
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = "MFSC logo"
        }, LinearLayout.LayoutParams(dp(82), dp(27)).apply { marginEnd = dp(12) })
        val brandText = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        brandText.addView(TextView(this).apply {
            text = "Bill"
            textSize = 18f
            setTextColor(Color.rgb(32, 63, 86))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        })
        brandText.addView(TextView(this).apply {
            text = "MST Fatema Sewing Corner"
            textSize = 12f
            setTextColor(Color.rgb(113, 129, 141))
        })
        brand.addView(brandText, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        brand.addView(TextView(this).apply {
            text = "×"
            textSize = 25f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(82, 109, 130))
            contentDescription = "Close navigation menu"
            setOnClickListener { closeNavigationDrawer() }
        }, LinearLayout.LayoutParams(dp(40), dp(40)))
        drawer.addView(brand)
        drawer.addView(View(this).apply {
            setBackgroundColor(Color.rgb(231, 235, 239))
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)))
        drawer.addView(TextView(this).apply {
            text = "SALES & DOCUMENTS"
            textSize = 10f
            letterSpacing = .12f
            setTextColor(Color.rgb(113, 129, 141))
            setPadding(dp(8), dp(20), 0, dp(8))
        })

        fun item(title: String, icon: String, active: Boolean = false, action: () -> Unit) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), 0, dp(10), 0)
                background = rounded(
                    if (active) 0xffe1f4f1.toInt() else Color.WHITE,
                    if (active) 0xffc7e5df.toInt() else Color.TRANSPARENT,
                    10
                )
                setOnClickListener {
                    closeNavigationDrawer()
                    action()
                }
            }
            row.addView(TextView(this).apply {
                text = icon
                textSize = 18f
                gravity = Gravity.CENTER
                setTextColor(if (active) Color.rgb(11, 155, 148) else Color.rgb(82, 109, 130))
            }, LinearLayout.LayoutParams(dp(34), ViewGroup.LayoutParams.MATCH_PARENT))
            row.addView(TextView(this).apply {
                text = title
                textSize = 14f
                setTextColor(if (active) Color.rgb(8, 124, 120) else Color.rgb(45, 65, 81))
                setTypeface(typeface, if (active) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
            })
            drawer.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(50)).apply {
                bottomMargin = dp(5)
            })
        }

        item("Bills & Challans", "▤", selectedType == "bill") { showHome("bill") }
        item("Price Quotations", "▧", selectedType == "quotation") { showHome("quotation") }
        drawer.addView(View(this).apply {
            setBackgroundColor(Color.rgb(231, 235, 239))
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)).apply {
            topMargin = dp(14)
            bottomMargin = dp(14)
        })
        item("New Bill / Challan", "＋") { showEditor("bill", null) }
        item("New Price Quotation", "＋") { showEditor("quotation", null) }
        drawer.addView(TextView(this).apply {
            text = "MANAGEMENT"
            textSize = 10f
            letterSpacing = .12f
            setTextColor(Color.rgb(113, 129, 141))
            setPadding(dp(8), dp(18), 0, dp(8))
        })
        item("Customers & Addresses", "♙") { showCustomers() }
        item("Change Password", "⌑") { showPasswordPage() }
        item("SQLite Backup / Restore", "▣") { showBackupPage() }
        val spacer = View(this)
        drawer.addView(spacer, LinearLayout.LayoutParams(1, 0, 1f))
        drawer.addView(TextView(this).apply {
            text = "Stored securely on this device"
            textSize = 11f
            setTextColor(Color.rgb(113, 129, 141))
            setPadding(dp(8), dp(10), 0, dp(10))
        })
        item("Log out", "↪") {
            session.edit().putBoolean("authenticated", false).apply()
            showLogin()
        }

        val drawerWidth = minOf(dp(320), resources.displayMetrics.widthPixels - dp(56))
        frame.addView(drawer, FrameLayout.LayoutParams(drawerWidth, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.START))
        navigationDrawer = drawer
        navigationScrim = scrim
        return frame
    }

    private fun showSetup() {
        screenBackAction = null
        navigationDrawer = null
        navigationScrim = null
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = android.view.Gravity.CENTER
            setPadding(dp(24), dp(24), dp(24), dp(24))
            minimumHeight = resources.displayMetrics.heightPixels
        }
        val card = panel().apply { setPadding(dp(24), dp(25), dp(24), dp(24)) }
        card.addView(ImageView(this).apply {
            setImageResource(R.drawable.mfsc_logo)
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = "MFSC logo"
        }, LinearLayout.LayoutParams(dp(144), dp(45)).apply { bottomMargin = dp(15) })
        card.addView(TextView(this).apply {
            text = "Set up your account"
            textSize = 25f
            setTextColor(Color.rgb(32, 63, 86))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(0, dp(7), 0, 0)
        })
        card.addView(TextView(this).apply {
            text = "Create the owner login for this bill and quotation project."
            textSize = 13f
            setTextColor(Color.rgb(113, 129, 141))
            setPadding(0, dp(8), 0, dp(15))
        })
        val username = field("Username")
        val password = field("Six-digit password", true)
        val confirm = field("Confirm password", true)
        username.filters = arrayOf(android.text.InputFilter.LengthFilter(50))
        password.filters = arrayOf(android.text.InputFilter.LengthFilter(6))
        confirm.filters = arrayOf(android.text.InputFilter.LengthFilter(6))
        card.addView(fieldGroup("Username", username))
        card.addView(fieldGroup("Password (6 digits)", password))
        card.addView(fieldGroup("Confirm password", confirm))
        card.addView(primaryButton("Create account") {
            val name = username.text.toString().trim()
            val pass = password.text.toString()
            if (!Regex("[A-Za-z0-9._-]{3,50}").matches(name)) {
                username.error = "Use 3-50 letters, numbers, dots, underscores or hyphens"
                return@primaryButton
            }
            if (!Regex("[0-9]{6}").matches(pass)) {
                password.error = "Password must contain exactly six digits"
                return@primaryButton
            }
            if (pass != confirm.text.toString()) {
                confirm.error = "Passwords do not match"
                return@primaryButton
            }
            if (store.createAccount(name, pass)) {
                session.edit().putBoolean("authenticated", true).apply()
                showHome("bill")
            } else {
                showToast("The account could not be created.", true)
            }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46)).apply { topMargin = dp(3) })
        card.addView(TextView(this).apply {
            text = "Choose a username you can remember. Your six-digit password is stored as a salted hash."
            textSize = 11f
            setTextColor(Color.rgb(117, 131, 141))
            setPadding(0, dp(14), 0, 0)
        })
        content.addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        showScreen(page(content))
    }

    private fun showLogin() {
        screenBackAction = null
        navigationDrawer = null
        navigationScrim = null
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = android.view.Gravity.CENTER
            setPadding(dp(24), dp(24), dp(24), dp(24))
            minimumHeight = resources.displayMetrics.heightPixels
        }
        val card = panel().apply { setPadding(dp(24), dp(25), dp(24), dp(24)) }
        card.addView(ImageView(this).apply {
            setImageResource(R.drawable.mfsc_logo)
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = "MFSC logo"
        }, LinearLayout.LayoutParams(dp(144), dp(45)).apply { bottomMargin = dp(15) })
        card.addView(TextView(this).apply {
            text = "Sign in"
            textSize = 25f
            setTextColor(Color.rgb(32, 63, 86))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(0, dp(7), 0, 0)
        })
        card.addView(TextView(this).apply {
            text = "Sign in to manage bills and price quotations."
            textSize = 13f
            setTextColor(Color.rgb(113, 129, 141))
            setPadding(0, dp(8), 0, dp(15))
        })
        val username = field("Username")
        val password = field("Six-digit password", true)
        username.filters = arrayOf(android.text.InputFilter.LengthFilter(50))
        password.filters = arrayOf(android.text.InputFilter.LengthFilter(6))
        card.addView(fieldGroup("Username", username))
        card.addView(fieldGroup("Password (6 digits)", password))
        card.addView(primaryButton("Sign in") {
            when (store.authenticate(username.text.toString(), password.text.toString())) {
                "success" -> {
                    session.edit().putBoolean("authenticated", true).apply()
                    showHome("bill")
                }
                "locked" -> showToast("Too many attempts. Try again in five minutes.", true)
                else -> showToast("Incorrect username or password.", true)
            }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46)).apply { topMargin = dp(3) })
        content.addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        showScreen(page(content))
    }

    private fun showHome(
        selectedType: String,
        search: String = "",
        fromDate: String = "",
        toDate: String = ""
    ) {
        screenBackAction = null
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(243, 245, 248))
        }
        root.addView(header("MST Fatema Sewing Corner"))

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(24))
        }
        val typeName = if (selectedType == "quotation") "quotation" else "bill"
        val pageHeading = TextView(this).apply {
            text = if (selectedType == "quotation") "Manual Sales Price Quotations" else "Bills & Challans"
            textSize = 22f
            setTextColor(Color.rgb(32, 63, 86))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(dp(3), dp(3), 0, dp(4))
        }
        content.addView(TextView(this).apply {
            text = "SALES & ACCOUNTS"
            textSize = 10f
            letterSpacing = .12f
            setTextColor(Color.rgb(11, 155, 148))
            setPadding(dp(3), 0, 0, dp(12))
        })
        content.addView(pageHeading)
        content.addView(primaryButton("＋  New ${if (selectedType == "quotation") "price quotation" else "bill / challan"}") {
            showEditor(typeName, null)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply {
            bottomMargin = dp(18)
        })

        val summary = store.summaryByType(typeName)
        val summaryCards = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        summaryCards.addView(summaryCard("▧", summary.first.toString(), if (typeName == "quotation") "Saved quotations" else "Saved bills", 0xffe0f1fc.toInt(), 0xff1887c1.toInt()))
        summaryCards.addView(summaryCard("৳", "৳ ${String.format(Locale.US, "%,.2f", summary.second)}", "Total document value", 0xfffff1c8.toInt(), 0xffcf8b00.toInt()))
        summaryCards.addView(summaryCard("◇", "No stock impact", if (typeName == "quotation") "Quotations are non-transactional" else "Bills stored for printing and records", 0xffe1f4f1.toInt(), 0xff138f87.toInt()))
        content.addView(summaryCards, panelLayout(dp(12)))

        val filterCard = panel().apply { setPadding(dp(15), dp(15), dp(15), dp(15)) }
        val searchInput = field("Search customer or document number").apply { setText(search) }
        filterCard.addView(fieldGroup("Search", searchInput))
        val dateFilters = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        dateFilters.addView(dateFilterButton("From", fromDate) { chosen ->
            showHome(typeName, searchInput.text.toString().trim(), chosen, toDate)
        }, LinearLayout.LayoutParams(0, dp(44), 1f).apply { marginEnd = dp(6) })
        dateFilters.addView(dateFilterButton("To", toDate) { chosen ->
            showHome(typeName, searchInput.text.toString().trim(), fromDate, chosen)
        }, LinearLayout.LayoutParams(0, dp(44), 1f).apply { marginStart = dp(6) })
        filterCard.addView(dateFilters)
        val filterActions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        filterActions.addView(primaryButton("⌕  Filter") {
            showHome(typeName, searchInput.text.toString().trim(), fromDate, toDate)
        }, LinearLayout.LayoutParams(0, dp(44), 1f).apply { marginEnd = dp(6); topMargin = dp(8) })
        filterActions.addView(secondaryButton("Reset") {
            showHome(typeName)
        }, LinearLayout.LayoutParams(0, dp(44), 1f).apply { marginStart = dp(6); topMargin = dp(8) })
        filterCard.addView(filterActions)
        content.addView(filterCard, panelLayout(dp(14)))

        content.addView(sectionTitle(if (selectedType == "quotation") "Saved quotations" else "Saved bills"))
        if (fromDate.isNotBlank() && toDate.isNotBlank() && fromDate > toDate) {
            content.addView(alertPanel("The start date must be on or before the end date."), panelLayout(dp(10)))
        }
        val documents = if (fromDate.isNotBlank() && toDate.isNotBlank() && fromDate > toDate) {
            emptyList()
        } else store.listDocuments(typeName, search, fromDate, toDate)
        content.addView(TextView(this).apply {
            text = "${documents.size} shown"
            textSize = 11f
            setTextColor(Color.rgb(125, 139, 150))
            setPadding(dp(3), 0, 0, dp(8))
        })
        if (documents.isEmpty()) {
            content.addView(panel().apply {
                addView(TextView(this@MainActivity).apply {
                    text = "No matching ${if (typeName == "quotation") "quotations" else "bills"} found."
                    gravity = android.view.Gravity.CENTER
                    setTextColor(Color.rgb(133, 147, 157))
                    setPadding(dp(16), dp(24), dp(16), dp(24))
                })
            })
        } else {
            documents.forEach { document ->
                val card = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(15), dp(14), dp(15), dp(12))
                    background = rounded(Color.WHITE, 0xffe5eaf0.toInt(), 14)
                    elevation = dp(1).toFloat()
                }
                val topLine = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = android.view.Gravity.CENTER_VERTICAL
                }
                topLine.addView(TextView(this).apply {
                    text = "${if (document.documentType == "quotation") "Quote" else "Bill"} #${document.billNumber}"
                    setTextColor(Color.rgb(32, 63, 86))
                    textSize = 14f
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                topLine.addView(TextView(this).apply {
                    text = document.date
                    textSize = 11f
                    setTextColor(Color.rgb(125, 139, 150))
                })
                card.addView(topLine)
                card.addView(TextView(this).apply {
                    text = document.customerName
                    textSize = 13f
                    setTextColor(Color.rgb(38, 61, 77))
                    setPadding(0, dp(7), 0, dp(3))
                })
                val reference = listOfNotNull(
                    document.indentNo.takeIf { it.isNotBlank() }?.let { "Indent: $it" },
                    document.poNo.takeIf { it.isNotBlank() }?.let { "PO: $it" }
                ).joinToString("  ·  ").ifBlank { "—" }
                val infoLine = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = android.view.Gravity.CENTER_VERTICAL
                }
                infoLine.addView(TextView(this).apply {
                    text = reference
                    textSize = 11f
                    setTextColor(Color.rgb(113, 129, 141))
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                infoLine.addView(TextView(this).apply {
                    text = "৳ ${String.format(Locale.US, "%,.2f", document.total)}"
                    textSize = 13f
                    setTextColor(Color.rgb(20, 44, 60))
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                })
                card.addView(infoLine)
                val actions = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(0, dp(9), 0, 0)
                }
                actions.addView(smallActionButton("View", R.drawable.ic_view, 0xffe6f2ff.toInt(), 0xff1769aa.toInt()) { showDetail(document.id) }, actionButtonLayout())
                actions.addView(smallActionButton("Edit", R.drawable.ic_edit, 0xfffff3d9.toInt(), 0xff996500.toInt()) {
                    val fullDocument = store.getDocument(document.id)
                    if (fullDocument == null) {
                        showToast("That document no longer exists.", true)
                    } else showEditor(fullDocument.documentType, fullDocument)
                }, actionButtonLayout())
                actions.addView(smallActionButton("Print", R.drawable.ic_print, 0xffe1f4f1.toInt(), 0xff087c78.toInt()) {
                    val fullDocument = store.getDocument(document.id)
                    if (fullDocument == null) {
                        showToast("That document no longer exists.", true)
                    } else printDocument(fullDocument, false)
                }, actionButtonLayout())
                actions.addView(smallActionButton("PDF", R.drawable.ic_download, 0xfffce9e7.toInt(), 0xffa43e35.toInt()) {
                    val fullDocument = store.getDocument(document.id)
                    if (fullDocument == null) {
                        showToast("That document no longer exists.", true)
                    } else downloadPdf(fullDocument, false)
                }, actionButtonLayout())
                card.addView(actions)
                content.addView(card)
                content.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(8)) })
            }
        }
        root.addView(page(content), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        showScreen(withNavigationDrawer(root, typeName))
    }

    private fun showEditor(documentType: String, existing: BillDocument?) {
        screenBackAction = {
            if (existing != null) showDetail(existing.id) else showHome(documentType)
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        val title = if (documentType == "quotation") "Price Quotation" else "Bill / Challan"
        root.addView(header("MST Fatema Sewing Corner") {
            if (existing != null) showDetail(existing.id) else showHome(documentType)
        })
        val pageHeading = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
            setBackgroundColor(Color.rgb(243, 245, 248))
        }
        pageHeading.addView(TextView(this).apply {
            text = "${if (existing == null) "New" else "Edit"} $title"
            textSize = 21f
            setTextColor(Color.rgb(35, 79, 110))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(pageHeading)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(24))
        }
        val document = existing ?: BillDocument(
            documentType = documentType,
            date = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        )

        val customer = AutoCompleteTextView(this).apply {
            hint = "Enter or select customer name"
            setText(document.customerName)
            filters = arrayOf(android.text.InputFilter.LengthFilter(150))
            setAdapter(autocompleteAdapter(store.customers()))
            setDropDownBackgroundDrawable(rounded(0xff202a49.toInt(), 0xff53618f.toInt(), 10))
            dropDownVerticalOffset = dp(10)
            setSingleLine(true)
            textSize = 14f
            setTextColor(Color.rgb(37, 62, 80))
            setHintTextColor(Color.rgb(142, 155, 164))
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = rounded(Color.WHITE, 0xffcfdbe4.toInt(), 8)
            setOnFocusChangeListener { _, hasFocus ->
                background = rounded(Color.WHITE, if (hasFocus) 0xff858dff.toInt() else 0xffcfdbe4.toInt(), 8)
                if (hasFocus && adapter.count > 0) post { showDropDown() }
            }
        }
        val address = field("Address").apply { setText(document.customerAddress); filters = arrayOf(android.text.InputFilter.LengthFilter(255)) }
        customer.setOnItemClickListener { parent, _, position, _ ->
            val selectedName = parent.getItemAtPosition(position).toString()
            address.setText(store.addressForCustomer(selectedName).orEmpty())
        }
        val indent = field("Indent number").apply { setText(document.indentNo); filters = arrayOf(android.text.InputFilter.LengthFilter(80)) }
        val po = field("PO number").apply { setText(document.poNo); filters = arrayOf(android.text.InputFilter.LengthFilter(80)) }
        val date = field("Date (YYYY-MM-DD)").apply { setText(document.date); filters = arrayOf(android.text.InputFilter.LengthFilter(10)) }
        val number = field("Enter document number").apply {
            setText(document.billNumber)
            filters = arrayOf(android.text.InputFilter.LengthFilter(20))
            setTextColor(Color.rgb(11, 155, 148))
        }
        val customerCard = panel().apply {
            setPadding(dp(17), dp(17), dp(17), dp(18))
        }
        customerCard.addView(sectionTitle("Customer details"))
        customerCard.addView(fieldGroup("Customer / business name *", customer))
        customerCard.addView(fieldGroup("$title number *", number))
        customerCard.addView(fieldGroup("Date (YYYY-MM-DD) *", date))
        customerCard.addView(fieldGroup("Indent number", indent))
        customerCard.addView(fieldGroup("PO number", po))
        customerCard.addView(fieldGroup("Address", address))
        content.addView(customerCard, panelLayout(dp(14)))
        lateinit var addRowAction: () -> Unit
        val itemSectionHeading = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(sectionTitle(if (documentType == "quotation") "Quotation Lines" else "Bill Items"),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        val addProductButton = primaryButton("＋ Add Product") {
            addRowAction()
        }.apply {
            textSize = 12f
            minHeight = dp(40)
            minimumHeight = dp(40)
        }
        itemSectionHeading.addView(addProductButton, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, dp(40)
        ).apply { marginStart = dp(8) })
        content.addView(itemSectionHeading)
        content.addView(TextView(this).apply {
            text = "Add products or services. Printed documents continue on another page when needed."
            textSize = 12f
            setTextColor(Color.rgb(117, 130, 140))
            setPadding(dp(2), 0, 0, dp(10))
        })

        val rows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(rows)
        val productSuggestions = store.productSuggestions()
        val descriptionSuggestions = productSuggestions.map { it.first }.distinct()
        val brandSuggestions = productSuggestions.map { it.second }.filter { it.isNotBlank() }.distinct()
        val rowInputs = mutableListOf<ItemInputs>()
        val subtotalValue = TextView(this).apply {
            text = "৳ 0.00"
            textSize = 14f
            setTextColor(Color.rgb(83, 111, 140))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }
        val grandTotalValue = TextView(this).apply {
            text = "৳ 0.00"
            textSize = 18f
            setTextColor(Color.rgb(83, 111, 140))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }
        val wordsValue = TextView(this).apply {
            text = "Zero Taka Only"
            textSize = 12f
            setTextColor(Color.rgb(67, 91, 109))
            setPadding(0, dp(5), 0, 0)
        }
        lateinit var updateSummary: () -> Unit
        updateSummary = {
            val subtotal = rowInputs.sumOf {
                roundMoney(
                    (it.quantity.text.toString().toDoubleOrNull() ?: 0.0) *
                        (it.price.text.toString().toDoubleOrNull() ?: 0.0)
                )
            }
            val total = roundMoney(subtotal)
            rowInputs.forEach { inputs ->
                val quantity = inputs.quantity.text.toString().toDoubleOrNull() ?: 0.0
                val price = inputs.price.text.toString().toDoubleOrNull() ?: 0.0
                inputs.lineTotal.text = "৳ ${formatMoney(roundMoney(quantity * price))}"
            }
            subtotalValue.text = "৳ ${formatMoney(subtotal)}"
            grandTotalValue.text = "৳ ${formatMoney(total)}"
            wordsValue.text = PdfGenerator.numberToWords(total)
        }

        fun summaryRow(labelText: String, value: TextView): LinearLayout =
            LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                addView(TextView(this@MainActivity).apply {
                    text = labelText
                    textSize = 13f
                    setTextColor(Color.rgb(82, 109, 130))
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(value)
                setPadding(0, dp(5), 0, dp(5))
            }

        fun updateItemSerials() {
            rowInputs.forEachIndexed { index, inputs ->
                val heading = inputs.row.getChildAt(0) as LinearLayout
                (heading.getChildAt(0) as TextView).text =
                    "SL. ${String.format(Locale.US, "%02d", rowInputs.size - index)}"
            }
        }

        fun addRow(item: BillItem?) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(13), dp(12), dp(13), dp(12))
                background = rounded(Color.WHITE, 0xffe6ebf0.toInt(), 14)
                elevation = dp(1).toFloat()
            }
            val description = autocompleteField("Item description", descriptionSuggestions).apply {
                setText(item?.description ?: "")
                filters = arrayOf(android.text.InputFilter.LengthFilter(180))
            }
            val brand = autocompleteField("Brand / Origin", brandSuggestions).apply {
                setText(item?.brandOrigin ?: "")
                filters = arrayOf(android.text.InputFilter.LengthFilter(120))
            }
            val quantity = field("Quantity").apply {
                inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
                setText(item?.let { formatAmount(it.quantity) } ?: "")
            }
            val unit = Spinner(this).apply {
                adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, unitOptions)
                val unitValue = item?.unit?.takeIf { it.isNotBlank() } ?: "Pcs"
                setSelection(unitOptions.indexOf(unitValue).coerceAtLeast(0))
            }
            val price = field("Enter rate").apply {
                inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
                setText(item?.let { formatAmount(it.unitPrice) } ?: "")
            }
            val lineTotal = TextView(this).apply {
                text = "৳ 0.00"
                textSize = 13f
                setTextColor(Color.rgb(52, 74, 90))
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                gravity = android.view.Gravity.CENTER_VERTICAL
                setPadding(dp(12), 0, dp(12), 0)
                background = rounded(0xffe1f4f1.toInt(), 0xffc7e5df.toInt(), 8)
            }
            val remove = Button(this).apply {
                text = "×"
                textSize = 19f
                setTextColor(Color.WHITE)
                isAllCaps = false
                background = rounded(Color.rgb(232, 63, 91), Color.rgb(232, 63, 91), 20)
                setOnClickListener {
                    if (rowInputs.size > 1) {
                        rows.removeView(row)
                        rowInputs.removeAll { it.row === row }
                        updateItemSerials()
                        updateSummary()
                    } else showToast("Keep at least one item.", true)
                }
            }
            val itemHeading = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
            }
            itemHeading.addView(TextView(this).apply {
                text = "SL. 01"
                textSize = 11f
                setTextColor(Color.rgb(11, 155, 148))
                setTypeface(typeface, android.graphics.Typeface.BOLD)
            }, LinearLayout.LayoutParams(0, dp(38), 1f))
            itemHeading.addView(remove, LinearLayout.LayoutParams(dp(34), dp(34)))
            row.addView(itemHeading)
            row.addView(fieldGroup("Description *", description))
            row.addView(fieldGroup("Brand / Origin", brand))
            val quantityAndUnit = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            quantityAndUnit.addView(fieldGroup("Quantity", quantity), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(8)
            })
            quantityAndUnit.addView(fieldGroup("Unit", unit), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(8)
            })
            row.addView(quantityAndUnit)
            val rateAndTaka = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(fieldGroup("Rate (৳)", price), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = dp(8)
                })
                addView(fieldGroup("Taka (৳)", lineTotal), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = dp(8)
                })
            }
            row.addView(rateAndTaka)
            rows.addView(row, 0)
            rows.addView(View(this).apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(8))
            }, 1)
            rowInputs.add(0, ItemInputs(row, description, brand, quantity, unit, price, lineTotal))
            updateItemSerials()
            listOf(quantity, price).forEach { input ->
                input.addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = updateSummary()
                    override fun afterTextChanged(s: Editable?) = Unit
                })
            }
        }
        addRowAction = { addRow(null) }
        if (existing?.items?.isNotEmpty() == true) existing.items.asReversed().forEach { addRow(it) } else addRow(null)
        val summaryCard = panel().apply { setPadding(dp(17), dp(15), dp(17), dp(16)) }
        summaryCard.addView(sectionTitle("Summary"))
        summaryCard.addView(summaryRow("Subtotal", subtotalValue))
        summaryCard.addView(View(this).apply {
            setBackgroundColor(Color.rgb(223, 230, 235))
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)).apply {
            topMargin = dp(8)
            bottomMargin = dp(8)
        })
        summaryCard.addView(summaryRow("Grand Total", grandTotalValue))
        summaryCard.addView(TextView(this).apply {
            text = "AMOUNT IN WORDS"
            textSize = 10f
            setTextColor(Color.rgb(115, 131, 146))
            setPadding(0, dp(10), 0, 0)
        })
        summaryCard.addView(wordsValue)
        content.addView(summaryCard, panelLayout(dp(14)))
        updateSummary()

        content.addView(primaryButton("${if (existing == null) "Save" else "Update"} ${if (documentType == "quotation") "quotation" else "bill"}") {
            val name = customer.text.toString().trim()
            if (name.isEmpty() || name.length > 150) {
                customer.error = "Customer name is required (150 characters maximum)"
                return@primaryButton
            }
            val documentNumber = number.text.toString().trim()
            if (documentNumber.length > 20) {
                number.error = "Document number must be 20 characters or fewer"
                return@primaryButton
            }
            if (address.text.length > 255 || indent.text.length > 80 || po.text.length > 80) {
                showToast("Address, indent number, or PO number is too long.", true)
                return@primaryButton
            }
            val dateValue = date.text.toString().trim()
            val dateParser = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { isLenient = false }
            val parsedDate = if (Regex("\\d{4}-\\d{2}-\\d{2}").matches(dateValue)) {
                dateParser.parse(dateValue, ParsePosition(0))
            } else null
            if (parsedDate == null || dateParser.format(parsedDate) != dateValue) {
                date.error = "Use YYYY-MM-DD"
                return@primaryButton
            }
            val items = mutableListOf<BillItem>()
            for (inputs in rowInputs) {
                val description = inputs.description.text.toString().trim()
                val brandOrigin = inputs.brand.text.toString().trim()
                val quantityText = inputs.quantity.text.toString().trim()
                val priceText = inputs.price.text.toString().trim()
                if (description.isEmpty() && brandOrigin.isEmpty() && quantityText.isEmpty() && priceText.isEmpty()) continue
                if (description.isEmpty() || description.length > 180 || brandOrigin.length > 120) {
                    inputs.description.error = "Enter an item description (180 characters maximum)"
                    return@primaryButton
                }
                val quantity = quantityText.toDoubleOrNull()
                val price = priceText.toDoubleOrNull()
                if (quantity == null || price == null ||
                    !quantity.isFinite() || !price.isFinite() ||
                    quantity <= 0 || quantity > 99999999 ||
                    price < 0 || price > 9999999999
                ) {
                    showToast("Enter a positive quantity and a valid unit price.", true)
                    return@primaryButton
                }
                items += BillItem(
                    description,
                    brandOrigin,
                    quantity,
                    unitOptions[inputs.unit.selectedItemPosition],
                    price
                )
            }
            if (items.isEmpty()) {
                showToast("Add at least one item.", true)
                return@primaryButton
            }
            val subtotal = items.sumOf { it.total }
            if (!subtotal.isFinite() || subtotal > 9999999999.99) {
                showToast("The document total is above the supported limit.", true)
                return@primaryButton
            }
            document.customerName = name
            document.customerAddress = address.text.toString().trim()
            document.billNumber = documentNumber
            document.indentNo = indent.text.toString().trim()
            document.poNo = po.text.toString().trim()
            document.date = dateValue
            document.items = items
            try {
                val savedId = if (existing == null) store.createDocument(document) else {
                    store.updateDocument(document)
                    existing.id
                }
                showDetail(savedId)
                showToast(if (existing == null) "Document saved successfully." else "Document updated successfully.")
            } catch (error: Exception) {
                showToast("The document could not be saved: ${error.localizedMessage ?: "database error"}", true)
            }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)))
        content.addView(secondaryButton("Cancel") {
            if (existing != null) showDetail(existing.id) else showHome(documentType)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44)).apply {
            topMargin = dp(8)
        })

        root.addView(page(content), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        showScreen(withNavigationDrawer(root, documentType))
    }

    private fun showCustomers(editingCustomerId: Long? = null) {
        screenBackAction = { showHome("bill") }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(243, 245, 248))
        }
        root.addView(header("Customers & Addresses") { showHome("bill") })
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(24))
        }
        val editingCustomer = editingCustomerId?.let { id ->
            store.customerRecords().firstOrNull { it.id == id }
        }
        val name = field("Customer / business name").apply {
            setText(editingCustomer?.name.orEmpty())
            filters = arrayOf(android.text.InputFilter.LengthFilter(150))
        }
        val address = field("Address").apply {
            setText(editingCustomer?.address.orEmpty())
            filters = arrayOf(android.text.InputFilter.LengthFilter(255))
        }
        content.addView(panel().apply {
            setPadding(dp(16), dp(16), dp(16), dp(16))
            addView(sectionTitle(if (editingCustomer == null) "Add customer" else "Edit customer details"))
            addView(fieldGroup("Customer / business name *", name))
            addView(fieldGroup("Address", address))
            addView(primaryButton("Save customer") {
                val customerName = name.text.toString().trim()
                val customerAddress = address.text.toString().trim()
                if (customerName.isEmpty() || customerName.length > 150 || customerAddress.length > 255) {
                    showToast("Enter a customer name (150 characters maximum) and a valid address.", true)
                    return@primaryButton
                }
                try {
                    if (editingCustomer == null) {
                        store.saveCustomerRecord(customerName, customerAddress)
                    } else if (!store.updateCustomer(editingCustomer.id, customerName, customerAddress)) {
                        showToast("The customer no longer exists.", true)
                        return@primaryButton
                    }
                    showCustomers()
                    showToast(if (editingCustomer == null) "Customer saved successfully." else "Customer details updated.")
                } catch (error: Exception) {
                    showToast(error.localizedMessage ?: "Customer details could not be saved. Check that the name is not already in use.", true)
                }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46)).apply {
                topMargin = dp(12)
            })
            if (editingCustomer != null) {
                addView(secondaryButton("Cancel edit") { showCustomers() },
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(42)).apply {
                        topMargin = dp(8)
                    })
            }
        }, panelLayout(dp(14)))
        content.addView(sectionTitle("Saved customers"))
        val customers = store.customerRecords()
        if (customers.isEmpty()) {
            content.addView(TextView(this).apply {
                text = "Customers saved with a document will appear here."
                textSize = 13f
                setTextColor(Color.rgb(113, 129, 141))
            })
        }
        customers.forEach { customer ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), dp(12), dp(12), dp(12))
                background = rounded(Color.WHITE, 0xffe6ebf0.toInt(), 10)
            }
            val details = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            details.addView(TextView(this).apply {
                text = customer.name
                textSize = 14f
                setTextColor(Color.rgb(32, 63, 86))
                setTypeface(typeface, android.graphics.Typeface.BOLD)
            })
            details.addView(TextView(this).apply {
                text = customer.address.ifBlank { "No address saved" }
                textSize = 12f
                setTextColor(Color.rgb(113, 129, 141))
                setPadding(0, dp(4), 0, 0)
            })
            row.addView(details, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(customerActionIcon("Edit ${customer.name}", "✎", false) {
                showCustomers(customer.id)
            }, LinearLayout.LayoutParams(dp(42), dp(42)).apply { marginStart = dp(6) })
            row.addView(customerActionIcon("Delete ${customer.name}", "×", true) {
                AlertDialog.Builder(this)
                    .setTitle("Delete customer?")
                    .setMessage("Saved bills and quotations will not be changed.")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Delete") { _, _ ->
                        if (store.deleteCustomer(customer.id)) {
                            showCustomers()
                            showToast("Customer deleted successfully.")
                        } else showToast("The customer no longer exists.", true)
                    }
                    .show()
            }, LinearLayout.LayoutParams(dp(42), dp(42)).apply { marginStart = dp(6) })
            content.addView(row, panelLayout(dp(8)))
        }
        root.addView(page(content), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        showScreen(withNavigationDrawer(root, ""))
    }

    private fun showPasswordPage() {
        screenBackAction = { showHome("bill") }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(243, 245, 248))
        }
        root.addView(header("Change Password") { showHome("bill") })
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(24))
        }
        val current = field("Current six-digit password", true)
        val next = field("New six-digit password", true)
        val confirmation = field("Confirm new password", true)
        content.addView(panel().apply {
            setPadding(dp(16), dp(16), dp(16), dp(16))
            addView(sectionTitle("Update owner password"))
            addView(fieldGroup("Current password", current))
            addView(fieldGroup("New password", next))
            addView(fieldGroup("Confirm new password", confirmation))
            addView(primaryButton("Change password") {
                val newPassword = next.text.toString()
                if (!newPassword.matches(Regex("[0-9]{6}"))) {
                    next.error = "Use exactly six digits."
                    return@primaryButton
                }
                if (newPassword != confirmation.text.toString()) {
                    confirmation.error = "Passwords do not match."
                    return@primaryButton
                }
                if (store.changePassword(current.text.toString(), newPassword)) {
                    showToast("Password changed successfully.")
                    current.text.clear()
                    next.text.clear()
                    confirmation.text.clear()
                } else {
                    current.error = "Current password is incorrect."
                    showToast("The current password is incorrect.", true)
                }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46)).apply {
                topMargin = dp(12)
            })
        })
        root.addView(page(content), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        showScreen(withNavigationDrawer(root, ""))
    }

    private fun showBackupPage() {
        screenBackAction = { showHome("bill") }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(243, 245, 248))
        }
        root.addView(header("SQLite Backup / Restore") { showHome("bill") })
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(24))
        }
        content.addView(panel().apply {
            setPadding(dp(16), dp(16), dp(16), dp(16))
            addView(sectionTitle("Download a backup"))
            addView(TextView(this@MainActivity).apply {
                text = "Save a consistent SQLite snapshot of this device's bills, quotations, customers, and account."
                textSize = 13f
                setTextColor(Color.rgb(113, 129, 141))
                setPadding(0, 0, 0, dp(12))
            })
            addView(primaryButton("Download SQLite backup") {
                val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "application/vnd.sqlite3"
                    putExtra(Intent.EXTRA_TITLE, "mfsc-pad-backup-${SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())}.sqlite")
                }
                startActivityForResult(intent, requestBackupExport)
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46)))
            addView(sectionTitle("Restore a backup"))
            addView(TextView(this@MainActivity).apply {
                text = "Restoring replaces all data on this device. Choose a compatible backup; you will sign in again afterward."
                textSize = 13f
                setTextColor(Color.rgb(154, 64, 55))
                setPadding(0, 0, 0, dp(12))
            })
            addView(secondaryButton("Choose backup file") {
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "*/*"
                    putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/vnd.sqlite3", "application/x-sqlite3", "application/octet-stream"))
                }
                startActivityForResult(intent, requestBackupRestore)
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46)))
        })
        root.addView(page(content), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        showScreen(withNavigationDrawer(root, ""))
    }

    private fun showDetail(id: Long) {
        val document = store.getDocument(id)
        if (document == null) {
            showToast("That document no longer exists.", true)
            showHome("bill")
            return
        }
        screenBackAction = { showHome(document.documentType) }
        val typeName = document.documentType
        val title = if (typeName == "quotation") "Price quotation" else "Bill"
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(243, 245, 248))
        }
        root.addView(header("MST Fatema Sewing Corner") { showHome(typeName) })
        val toolbar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
            setBackgroundColor(Color.rgb(243, 245, 248))
        }
        toolbar.addView(TextView(this).apply {
            text = "$title #${document.billNumber}"
            textSize = 21f
            setTextColor(Color.rgb(35, 79, 110))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        })
        val primaryActions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(9), 0, 0)
        }
        primaryActions.addView(secondaryButton("Edit") { showEditor(typeName, document) }, actionButtonLayout())
        primaryActions.addView(secondaryButton("＋ New") { showEditor(typeName, null) }, actionButtonLayout())
        toolbar.addView(primaryActions)
        root.addView(toolbar)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(2), dp(16), dp(24))
        }
        var previewChallan = false
        val preview = object : View(this) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val width = MeasureSpec.getSize(widthMeasureSpec)
                setMeasuredDimension(width, (width * 792f / 612f).toInt())
            }

            override fun onDraw(canvas: android.graphics.Canvas) {
                super.onDraw(canvas)
                PdfGenerator.drawPreview(this@MainActivity, canvas, document, previewChallan, width.toFloat(), height.toFloat())
            }
        }.apply {
            setBackgroundColor(Color.WHITE)
            elevation = dp(3).toFloat()
            contentDescription = "Letter ${if (typeName == "quotation") "quotation" else "bill"} preview"
        }
        content.addView(sectionTitle("Document preview"))
        content.addView(preview, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        if (typeName == "bill") {
            val previewMode = secondaryButton("Preview delivery challan") {}
            previewMode.setOnClickListener {
                previewChallan = !previewChallan
                previewMode.text = if (previewChallan) "Show bill preview" else "Preview delivery challan"
                preview.contentDescription = if (previewChallan) "Letter delivery challan preview" else "Letter bill preview"
                preview.invalidate()
            }
            content.addView(previewMode, actionLayout())
        }
        content.addView(sectionTitle("Document actions"))
        content.addView(primaryButton("Download ${if (typeName == "quotation") "quotation" else "bill"} PDF") { downloadPdf(document, false) }, actionLayout())
        content.addView(secondaryButton("Print ${if (typeName == "quotation") "quotation" else "bill"}") { printDocument(document, false) }, actionLayout())
        if (typeName == "bill") {
            content.addView(primaryButton("Download challan PDF") { downloadPdf(document, true) }, actionLayout())
            content.addView(secondaryButton("Print challan") { printDocument(document, true) }, actionLayout())
        }
        content.addView(dangerButton("Delete $title") {
            AlertDialog.Builder(this@MainActivity)
                .setTitle("Delete $title")
                .setMessage("Delete this document permanently? This cannot be undone.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Delete") { _, _ ->
                    store.deleteDocument(document.id)
                    showHome(typeName)
                    showToast("Document deleted successfully.")
                }.show()
        }, actionLayout())
        root.addView(page(content), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        showScreen(withNavigationDrawer(root, typeName))
    }

    private fun downloadPdf(document: BillDocument, challan: Boolean) {
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
            checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        ) {
            pendingDownload = document to challan
            requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), 500)
            return
        }
        val savedPdf = try {
            PdfGenerator.create(this, document, challan)
        } catch (error: Exception) {
            showToast("PDF could not be saved: ${error.localizedMessage ?: "storage error"}", true)
            return
        }
        if (savedPdf == null) showToast("PDF could not be created.", true)
        else {
            showToast("Saved to Downloads: ${savedPdf.fileName}")
            showDownloadNotification(savedPdf)
        }
    }

    @Deprecated("Use the Activity Result API when migrating to AndroidX")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        when (requestCode) {
            500 -> {
                val pending = pendingDownload
                pendingDownload = null
                if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED && pending != null) {
                    downloadPdf(pending.first, pending.second)
                } else {
                    showToast("Storage permission is required to save the PDF.", true)
                }
            }
            501 -> {
                val savedPdf = pendingDownloadNotification
                pendingDownloadNotification = null
                if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED && savedPdf != null) {
                    postDownloadNotification(savedPdf)
                } else if (savedPdf != null) {
                    showToast("Enable notifications to see PDF download alerts.", true)
                }
            }
        }
    }

    private fun showDownloadNotification(savedPdf: PdfGenerator.SavedPdf) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            pendingDownloadNotification = savedPdf
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 501)
            return
        }
        postDownloadNotification(savedPdf)
    }

    @Suppress("DEPRECATION")
    private fun postDownloadNotification(savedPdf: PdfGenerator.SavedPdf) {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(
                    downloadNotificationChannelId,
                    "PDF downloads",
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    description = "Alerts when a PDF is saved to Downloads"
                }
            )
        }
        val message = "${savedPdf.fileName} saved to Downloads"
        val openPdfIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(savedPdf.uri, "application/pdf")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val openPdfPendingIntent = PendingIntent.getActivity(
            this,
            savedPdf.uri.hashCode(),
            openPdfIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, downloadNotificationChannelId)
        } else {
            Notification.Builder(this)
        }
        val notification = builder
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("Download complete")
            .setContentText(message)
            .setStyle(Notification.BigTextStyle().bigText(message))
            .setContentIntent(openPdfPendingIntent)
            .setCategory(Notification.CATEGORY_STATUS)
            .setAutoCancel(true)
            .build()
        manager.notify((System.currentTimeMillis() % Int.MAX_VALUE).toInt(), notification)
    }

    private fun printDocument(document: BillDocument, challan: Boolean) {
        val manager = getSystemService(Context.PRINT_SERVICE) as PrintManager
        val title = "Fatema ${if (challan) "challan" else document.documentType} ${document.billNumber}"
        manager.print(title, PdfGenerator.PdfPrintAdapter(this, document, challan), PrintAttributes.Builder()
            .setMediaSize(PrintAttributes.MediaSize.NA_LETTER)
            .setColorMode(PrintAttributes.COLOR_MODE_COLOR)
            .build())
    }

    private fun summaryCard(
        icon: String,
        value: String,
        caption: String,
        backgroundColor: Int,
        foregroundColor: Int
    ): LinearLayout = panel().apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = android.view.Gravity.CENTER_VERTICAL
        setPadding(dp(16), dp(14), dp(16), dp(14))
        addView(TextView(this@MainActivity).apply {
            text = icon
            gravity = android.view.Gravity.CENTER
            textSize = 21f
            setTextColor(foregroundColor)
            background = rounded(backgroundColor, backgroundColor, 11)
        }, LinearLayout.LayoutParams(dp(42), dp(42)).apply { marginEnd = dp(13) })
        val textGroup = LinearLayout(this@MainActivity).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextView(this@MainActivity).apply {
                text = value
                textSize = 17f
                setTextColor(Color.rgb(32, 63, 86))
                setTypeface(typeface, android.graphics.Typeface.BOLD)
            })
            addView(TextView(this@MainActivity).apply {
                text = caption
                textSize = 12f
                setTextColor(Color.rgb(104, 119, 131))
                setPadding(0, dp(3), 0, 0)
            })
        }
        addView(textGroup)
    }.apply {
        elevation = dp(1).toFloat()
        layoutParams = panelLayout(dp(8))
    }

    private fun dateFilterButton(label: String, value: String, onSelected: (String) -> Unit): Button =
        secondaryButton("$label: ${value.ifBlank { "Any date" }}") {
            val current = Calendar.getInstance()
            val parts = value.split("-")
            val year = parts.getOrNull(0)?.toIntOrNull() ?: current.get(Calendar.YEAR)
            val month = (parts.getOrNull(1)?.toIntOrNull()?.minus(1)) ?: current.get(Calendar.MONTH)
            val day = parts.getOrNull(2)?.toIntOrNull() ?: current.get(Calendar.DAY_OF_MONTH)
            DatePickerDialog(this, { _, chosenYear, chosenMonth, chosenDay ->
                onSelected(String.format(Locale.US, "%04d-%02d-%02d", chosenYear, chosenMonth + 1, chosenDay))
            }, year, month.coerceIn(0, 11), day).apply {
                setButton(android.content.DialogInterface.BUTTON_NEUTRAL, "Clear") { _, _ -> onSelected("") }
            }.show()
        }.apply {
            textSize = 11f
            maxLines = 1
        }

    private fun alertPanel(message: String): TextView = TextView(this).apply {
        text = message
        textSize = 13f
        setTextColor(Color.rgb(154, 64, 55))
        setPadding(dp(13), dp(12), dp(13), dp(12))
        background = rounded(Color.rgb(255, 244, 242), 0xfff2d5d0.toInt(), 8)
    }

    private fun smallActionButton(
        text: String,
        iconResource: Int,
        backgroundColor: Int,
        foregroundColor: Int,
        action: () -> Unit
    ): Button =
        secondaryButton(text, action).apply {
            textSize = 11f
            minHeight = dp(36)
            minimumHeight = dp(36)
            setPadding(dp(2), 0, dp(2), 0)
            setTextColor(foregroundColor)
            background = rounded(backgroundColor, foregroundColor, 8)
            val icon = resources.getDrawable(iconResource, theme).mutate().apply {
                setTint(foregroundColor)
            }
            setCompoundDrawablesWithIntrinsicBounds(icon, null, null, null)
            compoundDrawablePadding = dp(4)
        }

    private fun actionButtonLayout(): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(0, dp(40), 1f).apply {
            marginEnd = dp(5)
        }

    private data class ItemInputs(
        val row: LinearLayout,
        val description: EditText,
        val brand: EditText,
        val quantity: EditText,
        val unit: Spinner,
        val price: EditText,
        val lineTotal: TextView
    )

    private fun field(hint: String, password: Boolean = false): EditText = EditText(this).apply {
        setHint(hint)
        setSingleLine(true)
        if (password) inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
        textSize = 14f
        setTextColor(Color.rgb(37, 62, 80))
        setHintTextColor(Color.rgb(142, 155, 164))
        setPadding(dp(12), dp(8), dp(12), dp(8))
        background = rounded(Color.WHITE, 0xffcfdbe4.toInt(), 8)
    }

    private fun autocompleteField(hint: String, suggestions: List<String>): AutoCompleteTextView =
        AutoCompleteTextView(this).apply {
            setHint(hint)
            setSingleLine(true)
            threshold = 1
            setAdapter(autocompleteAdapter(suggestions))
            setDropDownBackgroundDrawable(rounded(0xff202a49.toInt(), 0xff53618f.toInt(), 10))
            dropDownVerticalOffset = dp(10)
            textSize = 14f
            setTextColor(Color.rgb(37, 62, 80))
            setHintTextColor(Color.rgb(142, 155, 164))
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = rounded(Color.WHITE, 0xffcfdbe4.toInt(), 8)
            setOnFocusChangeListener { view, hasFocus ->
                view.background = rounded(Color.WHITE, if (hasFocus) 0xff858dff.toInt() else 0xffcfdbe4.toInt(), 8)
                if (hasFocus && adapter.count > 0) post { showDropDown() }
            }
        }

    private fun autocompleteAdapter(values: List<String>): ArrayAdapter<String> =
        object : ArrayAdapter<String>(this, android.R.layout.simple_dropdown_item_1line, values) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val option = (convertView as? TextView) ?: TextView(this@MainActivity)
                option.text = getItem(position) ?: ""
                option.textSize = 13f
                option.setTextColor(Color.WHITE)
                option.setPadding(dp(14), dp(14), dp(14), dp(14))
                return option
            }

            override fun getDropDownView(position: Int, convertView: View?, parent: ViewGroup): View {
                val option = (convertView as? TextView) ?: TextView(this@MainActivity)
                option.text = getItem(position) ?: ""
                option.textSize = 13f
                option.setTextColor(Color.WHITE)
                option.setPadding(dp(14), dp(14), dp(14), dp(14))
                option.background = rounded(0xff202a49.toInt(), Color.TRANSPARENT, 8)
                return option
            }
        }

    private fun customerActionIcon(
        description: String,
        symbol: String,
        destructive: Boolean,
        action: () -> Unit
    ): TextView = TextView(this).apply {
        text = symbol
        textSize = if (destructive) 22f else 19f
        gravity = Gravity.CENTER
        contentDescription = description
        setTextColor(if (destructive) Color.rgb(166, 75, 69) else Color.rgb(82, 116, 146))
        background = rounded(Color.WHITE, if (destructive) 0xffefd0cc.toInt() else 0xffdfe7ed.toInt(), 8)
        setOnClickListener { action() }
    }

    private fun label(text: String): TextView = TextView(this).apply {
        this.text = text
        textSize = 12f
        setTextColor(Color.rgb(82, 109, 130))
        setPadding(0, dp(4), 0, dp(5))
        setTypeface(typeface, android.graphics.Typeface.BOLD)
    }

    private fun sectionTitle(text: String): TextView = TextView(this).apply {
        this.text = text
        textSize = 17f
        setTextColor(Color.rgb(32, 63, 86))
        setPadding(dp(2), dp(17), 0, dp(9))
        setTypeface(typeface, android.graphics.Typeface.BOLD)
    }

    private fun primaryButton(text: String, action: () -> Unit): Button = Button(this).apply {
        this.text = text
        setAllCaps(false)
        textSize = 14f
        setTextColor(Color.WHITE)
        background = rounded(Color.rgb(11, 155, 148), 0xff0b9b94.toInt(), 9)
        setOnClickListener { action() }
        setPadding(dp(12), 0, dp(12), 0)
    }

    private fun secondaryButton(text: String, action: () -> Unit): Button = Button(this).apply {
        this.text = text
        setAllCaps(false)
        textSize = 13f
        setTextColor(Color.rgb(64, 83, 72))
        background = rounded(Color.WHITE, 0xffdfe5e0.toInt(), 8)
        setOnClickListener { action() }
        setPadding(dp(10), 0, dp(10), 0)
    }

    private fun dangerButton(text: String, action: () -> Unit): Button = Button(this).apply {
        this.text = text
        setAllCaps(false)
        textSize = 13f
        setTextColor(Color.rgb(154, 64, 55))
        background = rounded(Color.rgb(255, 244, 242), 0xffefd0cc.toInt(), 8)
        setOnClickListener { action() }
        setPadding(dp(10), 0, dp(10), 0)
    }

    private fun panel(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(Color.WHITE, 0xffe6ebf0.toInt(), 14)
        elevation = dp(2).toFloat()
    }

    private fun fieldGroup(title: String, input: View): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        addView(label(title))
        addView(input, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46)))
        setPadding(0, 0, 0, dp(10))
    }

    private fun rounded(color: Int, stroke: Int, radius: Int): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            setCornerRadius(dp(radius).toFloat())
            setStroke(dp(1), stroke)
        }

    private fun panelLayout(bottom: Int): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = bottom
        }

    private fun actionLayout(): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46)).apply {
            bottomMargin = dp(9)
        }

    private fun formatAmount(value: Double): String = String.format(Locale.US, "%,.2f", value).trimEnd('0').trimEnd('.')

    private fun formatMoney(value: Double): String = String.format(Locale.US, "%,.2f", value)

    private fun roundMoney(value: Double): Double = kotlin.math.floor(value * 100.0 + 0.5) / 100.0

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
