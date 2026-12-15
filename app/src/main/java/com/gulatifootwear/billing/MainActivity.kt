package com.gulatifootwear.billing

import android.Manifest
import android.app.Activity
import android.app.DatePickerDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.*
import android.graphics.BitmapFactory
import android.graphics.drawable.GradientDrawable
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.drawerlayout.widget.DrawerLayout
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import com.google.zxing.integration.android.IntentIntegrator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.max

private const val SHOP_NAME = "Gulati Footwear"
private const val SHOP_ADDRESS = "Opposite street no. 8, Kot Mangal Singh, Ludhiana"
private const val SHOP_PHONE = "7986156703"
private const val SHOP_UPI = "gulatitaranpreet78@oksbi"
private val GREEN = Color.rgb(24, 65, 51)
private val LIME = Color.rgb(198, 230, 113)
private val BG = Color.rgb(244, 247, 242)
private val INK = Color.rgb(30, 43, 36)

data class CartLine(val product: Product, var qty: Int = 1, var price: Double = product.sellingPrice)

class MainActivity : AppCompatActivity() {
    private lateinit var dao: ShopDao
    private lateinit var body: LinearLayout
    private var drawerLayout: DrawerLayout? = null
    private val cart = mutableListOf<CartLine>()
    private var gstEnabled = false
    private var gstPercent = 5.0
    private var discount = 0.0
    private var paymentMode = "Cash"
    private var customerName = ""
    private var customerPhone = ""
    private var editingInvoice: Invoice? = null
    private var currentScreen = "Dashboard"
    private var currentBackAction: (() -> Unit)? = null
    private val money: (Double) -> String = { "₹" + String.format(Locale("en", "IN"), "%,.2f", it) }

    private val scanner = registerForActivityResult(ScanContractCompat()) { barcode ->
        if (!barcode.isNullOrBlank()) handleBarcode(barcode)
    }
    private val requestCamera = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) scanner.launch(IntentIntegrator.REQUEST_CODE) else toast("Camera permission is needed to scan barcodes")
    }
    private val excelPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importExcel(uri)
    }

    private var productImageResult: ((String?) -> Unit)? = null
    private var pendingCameraPhoto: File? = null
    private val productCameraLauncher = registerForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        val captured = pendingCameraPhoto
        pendingCameraPhoto = null
        if (!success || captured == null || !captured.exists()) {
            captured?.delete()
            productImageResult?.invoke(null)
            productImageResult = null
        } else {
            lifecycleScope.launch {
                val savedPath = withContext(Dispatchers.IO) {
                    try {
                        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeFile(captured.absolutePath, bounds)
                        var sample = 1
                        while (bounds.outWidth / sample > 1600 || bounds.outHeight / sample > 1600) sample *= 2
                        val bitmap = BitmapFactory.decodeFile(captured.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
                            ?: throw IllegalStateException("Camera image could not be opened")
                        val scale = minOf(1f, 1400f / maxOf(bitmap.width, bitmap.height))
                        val resized = if (scale < 1f) Bitmap.createScaledBitmap(bitmap, (bitmap.width * scale).toInt(), (bitmap.height * scale).toInt(), true) else bitmap
                        val folder = File(filesDir, "product_images").apply { mkdirs() }
                        val target = File(folder, "product_${System.currentTimeMillis()}.jpg")
                        FileOutputStream(target).use { resized.compress(Bitmap.CompressFormat.JPEG, 78, it) }
                        if (resized !== bitmap) bitmap.recycle()
                        resized.recycle()
                        captured.delete()
                        if (target.exists() && target.length() > 0) target.absolutePath else null
                    } catch (_: Exception) { captured.delete(); null }
                }
                if (savedPath == null) toast("Unable to save product photo")
                productImageResult?.invoke(savedPath)
                productImageResult = null
            }
        }
    }

    private val restoreZipPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) confirmAndRestoreBackup(uri)
    }
    private var supplierPhotoSelection: MutableList<Uri>? = null
    private var supplierPhotoPreview: LinearLayout? = null
    private val supplierBillPhotoPicker = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { selected ->
        val target = supplierPhotoSelection ?: return@registerForActivityResult
        selected.take((3 - target.size).coerceAtLeast(0)).forEach { target.add(it) }
        renderSupplierPhotoSelection()
    }

    private fun renderSupplierPhotoSelection() {
        val row = supplierPhotoPreview ?: return
        row.removeAllViews()
        val selected = supplierPhotoSelection ?: mutableListOf()
        selected.forEachIndexed { index, uri ->
            val image = ImageView(this).apply {
                setImageURI(uri); scaleType = ImageView.ScaleType.CENTER_CROP
                layoutParams = LinearLayout.LayoutParams(105, 105).apply { rightMargin = 8 }
                setOnClickListener { showPhotoUri(uri) }
            }
            row.addView(image)
            row.addView(TextView(this).apply {
                text = "Remove"; setTextColor(Color.RED); setPadding(0, 0, 10, 0)
                setOnClickListener { selected.removeAt(index); renderSupplierPhotoSelection() }
            })
        }
    }

    private fun showPhotoUri(uri: Uri) {
        val image = ImageView(this).apply {
            setImageURI(uri); scaleType = ImageView.ScaleType.FIT_CENTER
            setBackgroundColor(Color.BLACK)
            setOnClickListener { scaleType = if (scaleType == ImageView.ScaleType.FIT_CENTER) ImageView.ScaleType.CENTER_CROP else ImageView.ScaleType.FIT_CENTER }
        }
        val dlg = AlertDialog.Builder(this).setTitle("Bill photo • Tap to zoom").setView(image).setPositiveButton("Close", null).create()
        dlg.show()
        dlg.window?.setLayout((resources.displayMetrics.widthPixels * .94).toInt(), (resources.displayMetrics.heightPixels * .78).toInt())
    }

    private fun saveSupplierBillPhotos(purchaseId: Long, uris: List<Uri>): List<String> {
        if (uris.isEmpty()) return emptyList()
        val folder = File(filesDir, "supplier_bill_photos").apply { mkdirs() }
        return uris.take(3).mapIndexedNotNull { index, uri ->
            try {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                var sample = 1
                while (bounds.outWidth / sample > 1800 || bounds.outHeight / sample > 1800) sample *= 2
                val bitmap = contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
                } ?: return@mapIndexedNotNull null
                val scale = minOf(1f, 1500f / maxOf(bitmap.width, bitmap.height))
                val resized = if (scale < 1f) Bitmap.createScaledBitmap(bitmap, (bitmap.width * scale).toInt(), (bitmap.height * scale).toInt(), true) else bitmap
                val file = File(folder, "purchase_${purchaseId}_${index + 1}.jpg")
                FileOutputStream(file).use { resized.compress(Bitmap.CompressFormat.JPEG, 82, it) }
                if (resized !== bitmap) bitmap.recycle()
                bitmap.recycle()
                if (file.exists() && file.length() > 0) file.absolutePath else null
            } catch (_: Exception) { null }
        }
    }

    private fun chooseProductPhoto(onSelected: (String?) -> Unit) {
        productImageResult = onSelected
        try {
            val folder = File(cacheDir, "camera_products").apply { mkdirs() }
            val capture = File(folder, "capture_${System.currentTimeMillis()}.jpg")
            pendingCameraPhoto = capture
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", capture)
            productCameraLauncher.launch(uri)
        } catch (e: Exception) {
            productImageResult = null
            toast("Unable to open camera: ${e.message}")
        }
    }

    private fun showProductPhoto(path: String?) {
        if (path.isNullOrBlank() || !File(path).exists()) {
            toast("No product photo available")
            return
        }
        val image = ImageView(this).apply {
            setImageURI(Uri.fromFile(File(path)))
            scaleType = ImageView.ScaleType.FIT_CENTER
            adjustViewBounds = true
            setBackgroundColor(Color.BLACK)
            setOnClickListener {
                scaleType = if (scaleType == ImageView.ScaleType.FIT_CENTER)
                    ImageView.ScaleType.CENTER_CROP else ImageView.ScaleType.FIT_CENTER
            }
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle("Product photo • Tap image to zoom")
            .setView(image)
            .setPositiveButton("Close", null)
            .create()
        dialog.setOnShowListener {
            dialog.window?.setLayout(
                (resources.displayMetrics.widthPixels * 0.92).toInt(),
                (resources.displayMetrics.heightPixels * 0.78).toInt()
            )
        }
        dialog.show()
        dialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.92).toInt(),
            (resources.displayMetrics.heightPixels * 0.78).toInt()
        )
    }

    private fun productPhotoControls(panel: LinearLayout, initialPath: String?, onPathChanged: (String?) -> Unit) {
        val preview = ImageView(this).apply {
            adjustViewBounds = true
            scaleType = ImageView.ScaleType.CENTER_CROP
            layoutParams = LinearLayout.LayoutParams(150, 150).apply { bottomMargin = 8 }
        }
        var currentPhotoPath = initialPath
        fun showPhoto(path: String?) {
            currentPhotoPath = path
            if (!path.isNullOrBlank() && File(path).exists()) {
                preview.setImageURI(Uri.fromFile(File(path)))
                preview.visibility = View.VISIBLE
            } else {
                preview.setImageDrawable(null)
                preview.visibility = View.GONE
            }
        }
        showPhoto(initialPath)
        preview.setOnClickListener { showProductPhoto(currentPhotoPath) }
        panel.addView(preview)
        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        actions.addView(Button(this).apply {
            text = if (initialPath.isNullOrBlank()) "Take photo (optional)" else "Take new photo"
            setOnClickListener {
                chooseProductPhoto { path ->
                    if (path != null) {
                        onPathChanged(path)
                        showPhoto(path)
                        text = "Take new photo"
                    }
                }
            }
        })
        actions.addView(Button(this).apply {
            text = "Remove photo"
            visibility = if (initialPath.isNullOrBlank()) View.GONE else View.VISIBLE
            setOnClickListener { onPathChanged(null); showPhoto(null); visibility = View.GONE }
        })
        panel.addView(actions)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        dao = ShopDatabase.get(this).dao()
        showHome()
    }

    private fun rounded(color: Int, radius: Float = 18f): GradientDrawable =
        GradientDrawable().apply { setColor(color); cornerRadius = radius; setStroke(1, Color.rgb(229, 235, 226)) }

    private fun baseScreen(title: String, backAction: () -> Unit = { showHome() }) {
        currentScreen = title
        currentBackAction = backAction
        val drawer = DrawerLayout(this)
        drawerLayout = drawer
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(BG) }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(16, 12, 12, 12); setBackgroundColor(GREEN)
        }
        val logo = ImageView(this).apply {
            setImageResource(R.drawable.ic_gulati_logo)
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = "Gulati Footwear logo"
        }
        header.addView(logo, LinearLayout.LayoutParams(42, 42).apply { rightMargin = 12 })
        if (title != "Gulati Footwear") {
            header.addView(TextView(this).apply {
                text = "‹"; textSize = 32f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
                setPadding(4, 0, 14, 0); setOnClickListener { backAction() }
                contentDescription = "Back"
            }, LinearLayout.LayoutParams(-2, -2))
        }
        val titleView = TextView(this).apply {
            text = title; textSize = 20f; setTextColor(Color.WHITE); typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        }
        header.addView(titleView, LinearLayout.LayoutParams(0, -2, 1f))
        val menu = TextView(this).apply {
            text = "☰"; textSize = 26f; setTextColor(LIME); gravity = Gravity.CENTER
            setPadding(14, 5, 10, 5); setOnClickListener { drawer.openDrawer(Gravity.LEFT) }
        }
        header.addView(menu)
        root.addView(header)
        val scroll = ScrollView(this)
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(16, 16, 16, 28) }
        scroll.addView(body)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        drawer.addView(root, DrawerLayout.LayoutParams(-1, -1))
        val nav = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.WHITE); setPadding(18, 24, 18, 18) }
        val brandHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(4, 4, 4, 22)
        }
        brandHeader.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_gulati_logo)
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = "Gulati Footwear logo"
        }, LinearLayout.LayoutParams(58, 58).apply { rightMargin = 12 })
        brandHeader.addView(TextView(this).apply {
            text = "GULATI\nFOOTWEAR"; textSize = 21f; setTextColor(Color.BLACK)
            typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
        })
        nav.addView(brandHeader)
        val navItems = listOf(
            "⌂   Dashboard" to { showHome() },
            "＋   New bill" to { newBill() },
            "▦   Product inventory" to { inventoryScreen() },
            "⇧   Import Excel products" to { pickExcel() },
            "▤   Bill history" to { historyScreen() },
            "▥   Profit & loss" to { analyticsScreen("Today") },
            "＋   Add shop expense" to { addExpenseDialog() },
            "♙   Wholesaler accounts" to { wholesalerScreen() },
            "🧶   Hosiery business accounts" to { hosieryAccountsScreen() },
            "🛢   Gulati Oils and Chemicals" to { oilChemicalScreen() },
            "🏠   Room Rental Management" to { startActivity(Intent(this, RoomRentalActivity::class.java)) },
            "⇧   Database backup & restore" to { backupScreen() },
            "ⓘ   Shop details" to { shopDetails() }
        )
        navItems.forEach { item ->
            nav.addView(TextView(this).apply {
                text = item.first; textSize = 16f; setTextColor(INK); setPadding(12, 15, 8, 15)
                background = rounded(BG, 12f)
                setOnClickListener { drawer.closeDrawer(Gravity.LEFT); item.second() }
            }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = 7 })
        }
        drawer.addView(nav, DrawerLayout.LayoutParams((resources.displayMetrics.widthPixels * .82f).toInt(), -1).apply { gravity = Gravity.LEFT })
        setContentView(drawer)
        body.alpha = 0f; body.translationY = 12f
        body.animate().alpha(1f).translationY(0f).setDuration(240).setInterpolator(DecelerateInterpolator()).start()
    }

    private fun label(value: String, size: Float = 14f): TextView =
        TextView(this).apply { text = value; textSize = size; setTextColor(INK); setPadding(2, 7, 2, 7) }

    private fun card(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; setPadding(15, 12, 15, 12); background = rounded(Color.WHITE)
    }.also { body.addView(it, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = 11 }) }

    private fun button(label: String, action: () -> Unit, primary: Boolean = true) {
        val b = TextView(this).apply {
            text = label; textSize = 15f; gravity = Gravity.CENTER; setPadding(14, 14, 14, 14)
            setTextColor(if (primary) Color.WHITE else GREEN)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            background = rounded(if (primary) GREEN else Color.WHITE, 14f)
            isClickable = true; isFocusable = true
            setOnClickListener {
                animate().scaleX(.97f).scaleY(.97f).setDuration(75).withEndAction {
                    scaleX = 1f; scaleY = 1f; action()
                }.start()
            }
        }
        body.addView(b, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = 9 })
    }

    private fun field(hint: String, value: String = "", type: Int = InputType.TYPE_CLASS_TEXT): EditText =
        EditText(this).apply {
            this.hint = hint; setText(value); inputType = type; textSize = 16f; setSingleLine(true)
            setPadding(12, 8, 12, 8); background = rounded(Color.WHITE, 12f)
        }

    private fun statCard(title: String, value: String, subtitle: String = "") {
        val c = card()
        c.addView(label(title, 13f))
        c.addView(TextView(this).apply {
            text = value; textSize = 25f; setTextColor(GREEN); typeface = Typeface.create("sans-serif", Typeface.BOLD)
        })
        if (subtitle.isNotBlank()) c.addView(label(subtitle, 12f))
    }

    private fun showHome() {
        baseScreen("Gulati Footwear")
        body.addView(label("Your shop, your sales — all in one place.", 14f))
        val today = dayRange()
        lifecycleScope.launch {
            val bills = withContext(Dispatchers.IO) { dao.invoicesBetween(today.first, today.second) }
            val sales = bills.sumOf { it.total }
            val items = withContext(Dispatchers.IO) { dao.salesItems(today.first, today.second) }
            statCard("TODAY'S BILLING", money(sales), "${bills.size} bills • ${items.sumOf { it.quantity }} pairs sold")
        }
        button("＋  Create new bill", { newBill() })
        button("▦  Product inventory", { inventoryScreen() }, false)
        button("⇧  Import products from Excel", { pickExcel() }, false)
        button("▤  Bill history", { historyScreen() }, false)
        button("▥  Profit & loss dashboard", { analyticsScreen("Today") }, false)
        button("＋  Add shop expense", { addExpenseDialog() }, false)
        button("♙  Wholesaler Accounts", { wholesalerScreen() }, false)
        button("🧶  Hosiery Business Accounts", { hosieryAccountsScreen() }, false)
        button("🛢  Gulati Oils and Chemicals", { oilChemicalScreen() }, false)
        button("🏠  Room Rental Management", { startActivity(Intent(this, RoomRentalActivity::class.java)) }, false)
        button("✉  Database backup & restore", { backupScreen() }, false)
        val info = card()
        info.addView(label("SHOP DETAILS", 12f))
        info.addView(label("$SHOP_ADDRESS\nPhone: $SHOP_PHONE\nUPI: $SHOP_UPI", 13f))
        info.addView(label("Offline mode • Barcode scanner • 80 mm PDF receipts", 12f))
    }

    private fun shopDetails() {
        AlertDialog.Builder(this).setTitle(SHOP_NAME)
            .setMessage("$SHOP_ADDRESS\nPhone: $SHOP_PHONE\nUPI: $SHOP_UPI\n\nReceipt width: 80 mm\nGST: optional")
            .setPositiveButton("OK", null).show()
    }

    private fun newBill() {
        if (cart.isNotEmpty()) {
            AlertDialog.Builder(this).setTitle("Continue current bill?")
                .setMessage("A bill draft is already in progress. Resume it or start a new bill?")
                .setPositiveButton("Resume draft") { _, _ -> renderBill() }
                .setNegativeButton("New bill") { _, _ -> clearBillDraft(); renderBill() }.show()
            return
        }
        clearBillDraft(); renderBill()
    }
    private fun clearBillDraft() {
        editingInvoice = null
        cart.clear(); gstEnabled = false; gstPercent = 5.0; discount = 0.0
        customerName = ""; customerPhone = ""; paymentMode = "Cash"
    }

    private fun renderBill() {
        baseScreen("Create bill")
        button("▦  Scan barcode", { startScan() })
        button("＋  Add item", { addProductDialog("", true) }, false)
        body.addView(label("SEARCH PRODUCTS", 12f))
        val search = field("Search by product name, barcode, brand or size")
        body.addView(search, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = 8 })
        val results = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(results)
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                val q = s?.toString()?.trim().orEmpty()
                results.removeAllViews()
                if (q.length >= 1) lifecycleScope.launch {
                    val found = withContext(Dispatchers.IO) { dao.searchProducts(q) }
                    if (search.text.toString().trim() != q) return@launch
                    found.take(12).forEach { p ->
                        val resultRow = LinearLayout(this@MainActivity).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.CENTER_VERTICAL
                            setPadding(8, 7, 8, 7)
                            background = rounded(Color.WHITE, 12f)
                        }
                        if (!p.imagePath.isNullOrBlank() && File(p.imagePath).exists()) {
                            val thumb = ImageView(this@MainActivity).apply {
                                setImageURI(Uri.fromFile(File(p.imagePath!!)))
                                scaleType = ImageView.ScaleType.CENTER_CROP
                                layoutParams = LinearLayout.LayoutParams(58, 58).apply { rightMargin = 10 }
                                contentDescription = "View product photo"
                                setOnClickListener { showProductPhoto(p.imagePath) }
                            }
                            resultRow.addView(thumb)
                        }
                        val item = TextView(this@MainActivity).apply {
                            text = "${p.name}  ${p.size}\n${p.barcode} • ${money(p.sellingPrice)} • Stock ${p.stock}"
                            textSize = 14f; setTextColor(INK); setPadding(6, 8, 8, 8)
                            setOnClickListener { addProductToCart(p); search.setText("") }
                        }
                        resultRow.addView(item, LinearLayout.LayoutParams(0, -2, 1f))
                        results.addView(resultRow, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = 5 })
                    }
                    if (found.isEmpty()) results.addView(label("No matching product found. Use barcode scan to add it."))
                }
            }
            override fun afterTextChanged(s: Editable?) {}
        })
        val customer = card()
        customer.addView(label("CUSTOMER DETAILS", 12f))
        val nameField = field("Customer name (optional)", customerName)
        val phoneField = field("Customer phone (optional)", customerPhone, InputType.TYPE_CLASS_PHONE)
        customer.addView(nameField); customer.addView(phoneField)
        nameField.addTextChangedListener(object : TextWatcher { override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}; override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { customerName = s?.toString().orEmpty() }; override fun afterTextChanged(s: Editable?) {} })
        phoneField.addTextChangedListener(object : TextWatcher { override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}; override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { customerPhone = s?.toString().orEmpty() }; override fun afterTextChanged(s: Editable?) {} })
        body.addView(label("BILL ITEMS", 12f))
        if (cart.isEmpty()) body.addView(label("Your cart is empty. Search or scan a product to begin."))
        cart.forEachIndexed { index, line ->
            val row = card()
            row.addView(label("${line.product.name}  ${line.product.size}", 16f))
            row.addView(label("${line.product.barcode} • ${money(line.price)} each • Cost ${money(line.product.purchasePrice)}", 12f))
            val controls = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            fun smallButton(caption: String, action: () -> Unit) = TextView(this).apply {
                text = caption; gravity = Gravity.CENTER; textSize = 17f; setTextColor(GREEN)
                setPadding(12, 8, 12, 8); background = rounded(BG, 10f); setOnClickListener { action() }
            }
            controls.addView(smallButton("−") { if (line.qty > 1) line.qty-- else cart.removeAt(index); renderBill() })
            controls.addView(TextView(this).apply { text = "  ${line.qty}  "; textSize = 16f; setTextColor(INK) })
            controls.addView(smallButton("+") { line.qty++; renderBill() })
            controls.addView(smallButton("Price") { editPrice(index) })
            controls.addView(smallButton("×") { cart.removeAt(index); renderBill() })
            row.addView(controls)
        }
        val totals = card()
        totals.addView(label("Subtotal     ${money(subtotal())}", 16f))
        val discountField = field("Discount amount ₹", if (discount > 0) discount.toString() else "", InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
        totals.addView(discountField)
        discountField.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { discount = s?.toString()?.toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0 }
            override fun afterTextChanged(s: Editable?) {}
        })
        val gstCheck = CheckBox(this).apply { text = "Apply GST"; isChecked = gstEnabled; setTextColor(INK) }
        totals.addView(gstCheck)
        gstCheck.setOnCheckedChangeListener { _, checked -> gstEnabled = checked }
        val gstField = field("GST %", gstPercent.toString(), InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
        totals.addView(gstField)
        gstField.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { gstPercent = s?.toString()?.toDoubleOrNull()?.coerceIn(0.0, 100.0) ?: 5.0 }
            override fun afterTextChanged(s: Editable?) {}
        })
        val payment = Spinner(this)
        payment.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, listOf("Cash", "UPI", "Card", "Other"))
        payment.setSelection(listOf("Cash", "UPI", "Card", "Other").indexOf(paymentMode).coerceAtLeast(0))
        totals.addView(label("Payment method")); totals.addView(payment)
        payment.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) { paymentMode = payment.selectedItem?.toString() ?: "Cash" }
        }
        totals.addView(TextView(this).apply {
            text = "GRAND TOTAL   ${money(total())}"; textSize = 22f; setTextColor(GREEN)
            typeface = Typeface.create("sans-serif", Typeface.BOLD); setPadding(0, 12, 0, 5)
        })
        button("Update total", {
            customerName = nameField.text.toString().trim(); customerPhone = phoneField.text.toString().trim()
            discount = discountField.text.toString().toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0
            gstEnabled = gstCheck.isChecked; gstPercent = gstField.text.toString().toDoubleOrNull()?.coerceIn(0.0, 100.0) ?: 5.0
            paymentMode = payment.selectedItem?.toString() ?: "Cash"; renderBill()
        }, false)
        button(if (editingInvoice == null) "✓  Generate PDF & save bill" else "✓  Save bill changes", {
            customerName = nameField.text.toString().trim(); customerPhone = phoneField.text.toString().trim()
            discount = discountField.text.toString().toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0
            gstEnabled = gstCheck.isChecked; gstPercent = gstField.text.toString().toDoubleOrNull()?.coerceIn(0.0, 100.0) ?: 5.0
            paymentMode = payment.selectedItem?.toString() ?: "Cash"
            if (cart.isEmpty()) toast("Add at least one item") else if (editingInvoice == null) createBill() else saveBillEdit()
        })
    }

    private fun addProductToCart(product: Product) {
        val existing = cart.find { it.product.id == product.id }
        if (existing != null) existing.qty++ else cart.add(CartLine(product))
        renderBill()
    }

    private fun subtotal() = cart.sumOf { it.qty * it.price }
    private fun taxable() = (subtotal() - discount).coerceAtLeast(0.0)
    private fun total() = taxable() * (1.0 + if (gstEnabled) gstPercent / 100.0 else 0.0)

    private fun startScan() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED)
            requestCamera.launch(Manifest.permission.CAMERA)
        else scanner.launch(IntentIntegrator.REQUEST_CODE)
    }

    private fun handleBarcode(barcode: String) {
        lifecycleScope.launch {
            val product = withContext(Dispatchers.IO) { dao.findByBarcode(barcode) }
            if (product != null) addProductToCart(product) else addProductDialog(barcode, true)
        }
    }

    private fun addProductDialog(scannedBarcode: String, addToCart: Boolean) {
        // New products use the shop's own sequential barcode series starting at G100.
        // Continue after the highest existing G-number and never reuse an existing barcode.
        lifecycleScope.launch {
            val existingBarcodes = withContext(Dispatchers.IO) { dao.allBarcodes() }
            val highestNumber = existingBarcodes.mapNotNull { code ->
                Regex("^G(\\d+)$", RegexOption.IGNORE_CASE)
                    .matchEntire(code.trim())?.groupValues?.get(1)?.toIntOrNull()
            }.maxOrNull() ?: 99
            val newBarcode = "G" + (maxOf(99, highestNumber) + 1)

            val panel = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(20, 4, 20, 0)
            }
            panel.addView(label("Auto-generated barcode: $newBarcode", 14f))
            var photoPath: String? = null
            productPhotoControls(panel, null) { photoPath = it }
            val name = field("Product name")
            val brand = field("Brand (optional)")
            val size = field("Size")
            val buy = field("Purchase price ₹", "", InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
            val sell = field("Selling price ₹", "", InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
            val stock = field("Opening stock quantity", "1", InputType.TYPE_CLASS_NUMBER)
            listOf(name, brand, size, buy, sell, stock).forEach { panel.addView(it) }

            AlertDialog.Builder(this@MainActivity).setTitle("New product • $newBarcode").setView(panel)
                .setPositiveButton("Save") { _, _ ->
                    val productName = name.text.toString().trim()
                    val selling = sell.text.toString().toDoubleOrNull()
                    if (productName.isBlank() || selling == null || selling < 0) {
                        toast("Product name and valid selling price are required")
                    } else lifecycleScope.launch {
                        val product = Product(
                            barcode = newBarcode,
                            name = productName,
                            brand = brand.text.toString().trim(),
                            size = size.text.toString().trim(),
                            purchasePrice = buy.text.toString().toDoubleOrNull() ?: 0.0,
                            sellingPrice = selling,
                            stock = stock.text.toString().toIntOrNull()?.coerceAtLeast(0) ?: 0,
                            imagePath = photoPath
                        )
                        val id = withContext(Dispatchers.IO) { dao.saveProduct(product) }
                        if (addToCart) {
                            cart.add(CartLine(product.copy(id = id)))
                            renderBill()
                        } else inventoryScreen()
                    }
                }.setNegativeButton("Cancel", null).show()
        }
    }

    private fun editPrice(index: Int) {
        val line = cart[index]; val input = field("Selling price ₹", line.price.toString(), InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
        AlertDialog.Builder(this).setTitle("Edit item price").setView(input)
            .setPositiveButton("Save") { _, _ -> input.text.toString().toDoubleOrNull()?.takeIf { it >= 0 }?.let { line.price = it }; renderBill() }
            .setNegativeButton("Cancel", null).show()
    }

    private fun inventoryScreen() {
        baseScreen("Product inventory")
        button("▦  Scan barcode to add product", { startScan() })
        button("⇧  Import Excel (.xlsx)", { pickExcel() }, false)
        val search = field("Search inventory")
        body.addView(search)
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(list)
        fun load(q: String = "") {
            lifecycleScope.launch {
                val products = withContext(Dispatchers.IO) { if (q.isBlank()) dao.allProducts() else dao.searchProducts(q) }
                list.removeAllViews()
                products.forEach { p ->
                    val c = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL; setPadding(13, 11, 13, 11); background = rounded(Color.WHITE) }
                    if (!p.imagePath.isNullOrBlank() && File(p.imagePath).exists()) {
                        val thumb = ImageView(this@MainActivity).apply {
                            setImageURI(Uri.fromFile(File(p.imagePath!!)))
                            scaleType = ImageView.ScaleType.CENTER_CROP
                            layoutParams = LinearLayout.LayoutParams(88, 88).apply { bottomMargin = 6 }
                            contentDescription = "Tap to open product photo"
                            setOnClickListener { showProductPhoto(p.imagePath) }
                        }
                        c.addView(thumb)
                    }
                    c.addView(label("${p.name} ${p.size}", 16f))
                    c.addView(label("${p.barcode} • ${money(p.sellingPrice)} • Cost ${money(p.purchasePrice)} • Stock ${p.stock}", 12f))
                    val actions = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.HORIZONTAL }
                    actions.addView(TextView(this@MainActivity).apply { text = "Edit product"; setTextColor(GREEN); setPadding(0, 8, 18, 4); setOnClickListener { editProductDialog(p) } })
                    actions.addView(TextView(this@MainActivity).apply { text = "Delete product"; setTextColor(Color.RED); setPadding(12, 8, 8, 4); setOnClickListener {
                        AlertDialog.Builder(this@MainActivity).setTitle("Delete product?")
                            .setMessage("${p.name} (${p.barcode}) will be removed. Historical bills will remain.")
                            .setNegativeButton("Cancel", null).setPositiveButton("Delete") { _, _ ->
                                lifecycleScope.launch { withContext(Dispatchers.IO) { dao.deleteProduct(p.id) }; toast("Product deleted"); load(search.text.toString()) }
                            }.show()
                    } })
                    c.addView(actions)
                    list.addView(c, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = 8 })
                }
            }
        }
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { load(s.toString()) }
            override fun afterTextChanged(s: Editable?) {}
        })
        load()
    }

    private fun editProductDialog(p: Product) {
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(20, 4, 20, 0) }
        val name = field("Product name", p.name); val brand = field("Brand", p.brand); val size = field("Size", p.size)
        val buy = field("Purchase price ₹", p.purchasePrice.toString(), InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
        val sell = field("Selling price ₹", p.sellingPrice.toString(), InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
        val stock = field("Stock quantity", p.stock.toString(), InputType.TYPE_CLASS_NUMBER)
        var photoPath: String? = p.imagePath
        productPhotoControls(panel, p.imagePath) { photoPath = it }
        listOf(name, brand, size, buy, sell, stock).forEach { panel.addView(it) }
        AlertDialog.Builder(this).setTitle("Edit ${p.barcode}").setView(panel)
            .setPositiveButton("Save") { _, _ ->
                val updated = p.copy(name = name.text.toString().trim(), brand = brand.text.toString().trim(), size = size.text.toString().trim(),
                    purchasePrice = buy.text.toString().toDoubleOrNull() ?: 0.0, sellingPrice = sell.text.toString().toDoubleOrNull() ?: p.sellingPrice,
                    stock = stock.text.toString().toIntOrNull()?.coerceAtLeast(0) ?: p.stock,
                    imagePath = photoPath)
                lifecycleScope.launch { withContext(Dispatchers.IO) { dao.saveProduct(updated) }; inventoryScreen() }
            }.setNegativeButton("Cancel", null).show()
    }

    private fun pickExcel() { excelPicker.launch(arrayOf("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")) }

    private fun importExcel(uri: Uri) {
        lifecycleScope.launch {
            try {
                val rows = withContext(Dispatchers.IO) { readXlsx(uri) }
                if (rows.size < 2) { toast("Excel file has no product rows"); return@launch }
                val headers = rows.first().map { it.trim().lowercase(Locale.ROOT) }
                fun col(vararg names: String) = headers.indexOfFirst { h -> names.any { h == it || h.contains(it) } }
                val barcode = col("barcode", "sku", "item code")
                val name = col("product name", "name", "item")
                val brand = col("brand", "company")
                val size = col("size")
                val cost = col("purchase price", "cost price", "buy price", "cost")
                val sell = col("selling price", "sale price", "price", "mrp")
                val stock = col("stock", "quantity", "qty")
                if (barcode < 0 || name < 0 || sell < 0) {
                    toast("Required Excel columns: Barcode, Product Name, Selling Price"); return@launch
                }
                var added = 0; var updated = 0; var skipped = 0
                rows.drop(1).forEach { r ->
                    fun value(i: Int) = if (i >= 0 && i < r.size) r[i].trim() else ""
                    val code = value(barcode); val title = value(name); val price = value(sell).replace(",", "").toDoubleOrNull()
                    if (code.isBlank() || title.isBlank() || price == null) { skipped++; return@forEach }
                    val existing = withContext(Dispatchers.IO) { dao.findByBarcode(code) }
                    val p = Product(id = existing?.id ?: 0, barcode = code, name = title,
                        brand = value(brand), size = value(size), purchasePrice = value(cost).replace(",", "").toDoubleOrNull() ?: existing?.purchasePrice ?: 0.0,
                        sellingPrice = price, stock = value(stock).toIntOrNull() ?: existing?.stock ?: 0)
                    withContext(Dispatchers.IO) { dao.saveProduct(p) }
                    if (existing == null) added++ else updated++
                }
                AlertDialog.Builder(this@MainActivity).setTitle("Excel import completed")
                    .setMessage("New products: $added\nUpdated products: $updated\nSkipped rows: $skipped")
                    .setPositiveButton("View inventory") { _, _ -> inventoryScreen() }.setNegativeButton("Home") { _, _ -> showHome() }.show()
            } catch (e: Exception) { toast("Excel import failed: ${e.message ?: "Invalid .xlsx file"}") }
        }
    }

    private fun readXlsx(uri: Uri): List<List<String>> {
        val input = contentResolver.openInputStream(uri) ?: error("Cannot open selected file")
        val entries = mutableMapOf<String, ByteArray>()
        ZipInputStream(input).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (!entry.isDirectory && (entry.name == "xl/worksheets/sheet1.xml" || entry.name == "xl/sharedStrings.xml")) {
                    entries[entry.name] = zip.readBytes()
                }
            }
        }
        val shared = mutableListOf<String>()
        fun parse(xml: ByteArray): List<List<String>> {
            val parser = XmlPullParserFactory.newInstance().newPullParser()
            parser.setInput(xml.inputStream(), "UTF-8")
            val rows = mutableListOf<List<String>>(); var row = mutableListOf<String>(); var cellValue = ""
            var inValue = false; var cellType = ""; var cellRef = ""
            while (parser.eventType != XmlPullParser.END_DOCUMENT) {
                when (parser.eventType) {
                    XmlPullParser.START_TAG -> when (parser.name) {
                        "row" -> row = mutableListOf()
                        "c" -> { cellType = parser.getAttributeValue(null, "t") ?: ""; cellRef = parser.getAttributeValue(null, "r") ?: ""; cellValue = "" }
                        "v", "t" -> inValue = true
                    }
                    XmlPullParser.TEXT -> if (inValue) cellValue += parser.text
                    XmlPullParser.END_TAG -> when (parser.name) {
                        "v", "t" -> inValue = false
                        "c" -> {
                            val letters = cellRef.takeWhile { it.isLetter() }
                            var col = 0
                            letters.forEach { col = col * 26 + (it.uppercaseChar() - 'A' + 1) }
                            while (row.size < col) row.add("")
                            val value = if (cellType == "s") cellValue.toIntOrNull()?.let { shared.getOrNull(it) } ?: "" else cellValue
                            if (col > 0) row[col - 1] = value
                        }
                        "row" -> if (row.isNotEmpty()) rows.add(row.toList())
                    }
                }
                parser.next()
            }
            return rows
        }
        entries["xl/sharedStrings.xml"]?.let { xml ->
            val parser = XmlPullParserFactory.newInstance().newPullParser(); parser.setInput(xml.inputStream(), "UTF-8")
            var inside = false; var value = ""
            while (parser.eventType != XmlPullParser.END_DOCUMENT) {
                when (parser.eventType) {
                    XmlPullParser.START_TAG -> if (parser.name == "si") { inside = true; value = "" }
                    XmlPullParser.TEXT -> if (inside) value += parser.text
                    XmlPullParser.END_TAG -> if (parser.name == "si") { shared.add(value); inside = false }
                }; parser.next()
            }
        }
        val sheet = entries["xl/worksheets/sheet1.xml"] ?: error("Cannot find first worksheet in Excel file")
        return parse(sheet)
    }

    private fun dayRange(): Pair<Long, Long> {
        val c = Calendar.getInstance(); c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0)
        val from = c.timeInMillis; c.add(Calendar.DAY_OF_MONTH, 1); return from to (c.timeInMillis - 1)
    }
    private fun monthRange(): Pair<Long, Long> {
        val c = Calendar.getInstance(); c.set(Calendar.DAY_OF_MONTH, 1); c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0)
        val from = c.timeInMillis; c.add(Calendar.MONTH, 1); return from to (c.timeInMillis - 1)
    }
    private fun yearRange(): Pair<Long, Long> {
        val c = Calendar.getInstance(); c.set(Calendar.MONTH, Calendar.JANUARY); c.set(Calendar.DAY_OF_MONTH, 1); c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0)
        val from = c.timeInMillis; c.add(Calendar.YEAR, 1); return from to (c.timeInMillis - 1)
    }

    private fun analyticsScreen(period: String) {
        baseScreen("Profit & loss")
        val selector = Spinner(this)
        val periods = listOf("Today", "This month", "This year")
        selector.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, periods)
        selector.setSelection(periods.indexOf(period).coerceAtLeast(0))
        body.addView(label("REPORT PERIOD")); body.addView(selector)
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(panel)
        fun load(selected: String) {
            lifecycleScope.launch {
                val range = when (selected) { "This month" -> monthRange(); "This year" -> yearRange(); else -> dayRange() }
                val invoices = withContext(Dispatchers.IO) { dao.invoicesBetween(range.first, range.second) }
                val items = withContext(Dispatchers.IO) { dao.salesItems(range.first, range.second) }
                val expenses = withContext(Dispatchers.IO) { dao.expenses(range.first, range.second) }
                val sales = invoices.sumOf { it.total }
                val cost = items.sumOf { it.quantity * it.purchasePrice }
                val gross = items.sumOf { it.quantity * (it.sellingPrice - it.purchasePrice) } - invoices.sumOf { it.discount }
                val expenseTotal = expenses.sumOf { it.amount }
                panel.removeAllViews()
                fun metric(title: String, value: String, hint: String = "") {
                    val c = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL; setPadding(15, 12, 15, 12); background = rounded(Color.WHITE) }
                    c.addView(label(title, 12f)); c.addView(TextView(this@MainActivity).apply { text = value; textSize = 23f; setTextColor(GREEN); typeface = Typeface.DEFAULT_BOLD })
                    if (hint.isNotBlank()) c.addView(label(hint, 12f))
                    panel.addView(c, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = 9 })
                }
                metric("TOTAL BILLING / SALES", money(sales), "${invoices.size} bills")
                metric("COST OF GOODS SOLD", money(cost), "Based on saved purchase price at sale")
                metric("GROSS PROFIT", money(gross))
                metric("SHOP EXPENSES", money(expenseTotal), "${expenses.size} recorded expenses")
                metric("ESTIMATED NET PROFIT", money(gross - expenseTotal), "Gross margin less bill discounts and recorded expenses")
                val note = TextView(this@MainActivity).apply { text = "Note: Profit reporting starts with bills created in Version 2.0. Older bills do not contain saved purchase-cost details. GST is not treated as profit."; textSize = 12f; setTextColor(Color.DKGRAY); setPadding(4, 8, 4, 12) }
                panel.addView(note)
                metric("ITEMS SOLD", items.sumOf { it.quantity }.toString())
                if (expenses.isNotEmpty()) {
                    panel.addView(label("EXPENSE DETAILS", 13f))
                    expenses.forEach { expense ->
                        val row = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL; setPadding(10, 8, 10, 8); background = rounded(Color.WHITE, 10f) }
                        row.addView(label("${expense.title} • ${money(expense.amount)} • ${SimpleDateFormat("dd MMM", Locale.getDefault()).format(Date(expense.createdAt))}", 13f))
                        val actions = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.HORIZONTAL }
                        actions.addView(TextView(this@MainActivity).apply { text = "Edit"; setTextColor(GREEN); setPadding(4, 8, 22, 4); setOnClickListener { editExpenseDialog(expense, selected) } })
                        actions.addView(TextView(this@MainActivity).apply { text = "Delete"; setTextColor(Color.RED); setPadding(8, 8, 8, 4); setOnClickListener {
                            AlertDialog.Builder(this@MainActivity).setTitle("Delete expense?").setMessage("Delete ${expense.title} (${money(expense.amount)})?")
                                .setNegativeButton("Cancel", null).setPositiveButton("Delete") { _, _ -> lifecycleScope.launch { withContext(Dispatchers.IO) { dao.deleteExpense(expense.id) }; load(selected) } }.show()
                        } })
                        row.addView(actions); panel.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = 6 })
                    }
                }
            }
        }
        selector.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) { load(periods[position]) }
        }
        load(period)
        button("＋  Record shop expense", { addExpenseDialog() }, false)
    }

    private fun addExpenseDialog() {
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(18, 5, 18, 0) }
        val title = field("Expense name (rent, electricity, transport...)")
        val amount = field("Amount ₹", "", InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
        val note = field("Note (optional)")
        panel.addView(title); panel.addView(amount); panel.addView(note)
        AlertDialog.Builder(this).setTitle("Add shop expense").setView(panel)
            .setPositiveButton("Save") { _, _ ->
                val value = amount.text.toString().toDoubleOrNull()
                if (title.text.isNullOrBlank() || value == null || value <= 0) toast("Enter expense name and valid amount")
                else lifecycleScope.launch {
                    withContext(Dispatchers.IO) { dao.addExpense(ShopExpense(createdAt = System.currentTimeMillis(), title = title.text.toString().trim(), amount = value, note = note.text.toString())) }
                    toast("Expense saved"); analyticsScreen("Today")
                }
            }.setNegativeButton("Cancel", null).show()
    }

    private fun editExpenseDialog(expense: ShopExpense, period: String) {
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(18, 5, 18, 0) }
        val title = field("Expense name", expense.title)
        val amount = field("Amount ₹", expense.amount.toString(), InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
        val note = field("Note", expense.note)
        panel.addView(title); panel.addView(amount); panel.addView(note)
        AlertDialog.Builder(this).setTitle("Edit shop expense").setView(panel)
            .setNegativeButton("Cancel", null).setPositiveButton("Save") { _, _ ->
                val value = amount.text.toString().toDoubleOrNull()
                if (title.text.isNullOrBlank() || value == null || value <= 0) toast("Enter a valid expense")
                else lifecycleScope.launch { withContext(Dispatchers.IO) { dao.updateExpense(expense.copy(title = title.text.toString().trim(), amount = value, note = note.text.toString())) }; analyticsScreen(period) }
            }.show()
    }

    private fun editBill(inv: Invoice) {
        lifecycleScope.launch {
            val items = withContext(Dispatchers.IO) { dao.invoiceItems(inv.id) }
            cart.clear()
            items.forEach { item ->
                val product = withContext(Dispatchers.IO) { dao.findByBarcode(item.barcode) }
                    ?: Product(id = item.productId, barcode = item.barcode, name = item.productName, size = item.size,
                        purchasePrice = item.purchasePrice, sellingPrice = item.sellingPrice, stock = 0)
                cart.add(CartLine(product, item.quantity, item.sellingPrice))
            }
            editingInvoice = inv
            customerName = inv.customerName; customerPhone = inv.customerPhone
            discount = inv.discount; gstEnabled = inv.gstPercent > 0; gstPercent = if (inv.gstPercent > 0) inv.gstPercent else 5.0
            paymentMode = inv.paymentMode
            renderBill()
        }
    }

    private fun saveBillEdit() {
        val old = editingInvoice ?: return
        val stamp = old.createdAt
        lifecycleScope.launch {
            val pdf = withContext(Dispatchers.IO) { generatePdf(old.invoiceNo, stamp) }
            val updated = old.copy(customerName = customerName, customerPhone = customerPhone, subtotal = subtotal(),
                discount = discount, gstPercent = if (gstEnabled) gstPercent else 0.0, total = total(), paymentMode = paymentMode, pdfPath = pdf.absolutePath)
            val items = cart.map { line -> InvoiceItem(invoiceId = old.id, createdAt = stamp, productId = line.product.id,
                barcode = line.product.barcode, productName = line.product.name, size = line.product.size,
                quantity = line.qty, sellingPrice = line.price, purchasePrice = line.product.purchasePrice) }
            try {
                withContext(Dispatchers.IO) { dao.replaceInvoiceAndAdjustStock(updated, items) }
                editingInvoice = null; cart.clear()
                toast("Bill updated and PDF regenerated")
                historyScreen()
            } catch (e: Exception) { toast(e.message ?: "Could not update bill") }
        }
    }

    private fun createBill() {
        val stamp = System.currentTimeMillis()
        val invoiceNo = "GF-" + SimpleDateFormat("yyMMdd-HHmmss", Locale.US).format(Date(stamp))
        val savedTotal = total()
        lifecycleScope.launch {
            val pdf = withContext(Dispatchers.IO) { generatePdf(invoiceNo, stamp) }
            val invoice = Invoice(createdAt = stamp, invoiceNo = invoiceNo, customerName = customerName, customerPhone = customerPhone,
                subtotal = subtotal(), discount = discount, gstPercent = if (gstEnabled) gstPercent else 0.0,
                total = total(), paymentMode = paymentMode, pdfPath = pdf.absolutePath)
            withContext(Dispatchers.IO) {
                val id = dao.saveInvoice(invoice)
                dao.saveInvoiceItems(cart.map { line ->
                    InvoiceItem(invoiceId = id, createdAt = stamp, productId = line.product.id, barcode = line.product.barcode,
                        productName = line.product.name, size = line.product.size, quantity = line.qty,
                        sellingPrice = line.price, purchasePrice = line.product.purchasePrice)
                })
                cart.forEach { dao.reduceStock(it.product.id, it.qty) }
            }
            cart.clear()
            AlertDialog.Builder(this@MainActivity).setTitle("Bill saved")
                .setMessage("Invoice $invoiceNo\nTotal ${money(savedTotal)}\nPDF created.")
                .setPositiveButton("Share PDF") { _, _ -> sharePdf(pdf, invoiceNo) }
                .setNeutralButton("New bill") { _, _ -> newBill() }.setNegativeButton("Home") { _, _ -> showHome() }
                .setCancelable(false).show()
        }
    }

    private fun generatePdf(invoiceNo: String, stamp: Long): File {
        // 80 mm thermal receipt width (PDF points).
        val width = (80.0 / 25.4 * 72.0).toInt()
        val left = 8f
        val right = width - 8f
        val contentWidth = right - left
        // Android's "sans-serif" family is Roboto; use it consistently in the PDF.
        val normal = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = Color.BLACK
            textSize = 7.2f
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        }
        val bold = Paint(normal).apply {
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
        }
        val small = Paint(normal).apply { textSize = 6.8f }
        val titlePaint = Paint(bold).apply { textSize = 11.5f }
        val itemRows = cart.map { line ->
            val itemName = line.product.name + if (line.product.size.isNotBlank()) " (Size ${line.product.size})" else ""
            wrapText(itemName, normal, 79f).ifEmpty { listOf(itemName) }
        }
        val rowHeight = 10f
        // Reserve enough vertical space for payment and both centered thank-you lines.
        // The previous 220pt base clipped the footer on otherwise normal receipts.
        val estimatedHeight = 290f +
            itemRows.sumOf { max(1, it.size) - 1 } * 10f + cart.size * 2f
        val doc = PdfDocument()
        val page = doc.startPage(PdfDocument.PageInfo.Builder(width, max(220, estimatedHeight.toInt()), 1).create())
        val canvas = page.canvas
        var y = 18f

        fun centered(text: String, paint: Paint, baseline: Float = y) {
            canvas.drawText(text, (width - paint.measureText(text)) / 2f, baseline, paint)
        }
        fun leftText(text: String, paint: Paint = normal, baseline: Float = y) {
            canvas.drawText(text, left, baseline, paint)
        }
        fun rightText(text: String, x: Float, paint: Paint = normal, baseline: Float = y) {
            canvas.drawText(text, x - paint.measureText(text), baseline, paint)
        }
        fun dottedRule() {
            // Keep the dotted separator visually distinct from the text above and below.
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK
                style = Paint.Style.STROKE
                strokeWidth = 0.65f
                pathEffect = DashPathEffect(floatArrayOf(1.2f, 2.0f), 0f)
            }
            y += 3f
            canvas.drawLine(left, y, right, y, p)
            y += 12f
        }

        // Shop name and details centered.
        centered(SHOP_NAME.uppercase(Locale.getDefault()), titlePaint)
        y += 12f
        wrapText(SHOP_ADDRESS, small, contentWidth).forEach { centered(it, small); y += 9f }
        centered("Phone: $SHOP_PHONE", small); y += 9f
        centered("UPI: $SHOP_UPI", small); y += 10f
        dottedRule()

        // Invoice and customer information aligned to the left.
        leftText("Invoice: $invoiceNo", normal); y += 10f
        leftText("Date: " + SimpleDateFormat("dd-MM-yyyy HH:mm", Locale("en", "IN")).format(Date(stamp)), normal); y += 10f
        if (customerName.isNotBlank()) { leftText("Customer: $customerName", normal); y += 10f }
        if (customerPhone.isNotBlank()) { leftText("Phone: $customerPhone", normal); y += 10f }
        dottedRule()

        // Four columns: item, quantity, rate and line total.
        val qtyRight = 116f
        val rateRight = 165f
        val totalRight = right
        val itemMaxWidth = qtyRight - left - 23f
        val headerPaint = Paint(bold).apply { textSize = 6.8f }
        leftText("Item", headerPaint)
        rightText("Qty", qtyRight, headerPaint)
        rightText("Rate", rateRight, headerPaint)
        rightText("Total", totalRight, headerPaint)
        y += 10f
        dottedRule()

        cart.forEachIndexed { index, line ->
            val name = line.product.name + if (line.product.size.isNotBlank()) " (Size ${line.product.size})" else ""
            val parts = wrapText(name, normal, itemMaxWidth).ifEmpty { listOf(name) }
            // Keep numeric values on the first item-name line, even when the name wraps.
            val firstLineBaseline = y + 8f
            rightText(line.qty.toString(), qtyRight, normal, firstLineBaseline)
            rightText(money(line.price), rateRight, small, firstLineBaseline)
            rightText(money(line.qty * line.price), totalRight, small, firstLineBaseline)
            parts.forEach { part ->
                leftText(part, normal, y + 8f)
                y += rowHeight
            }
            if (index < cart.lastIndex) y += 2f
        }
        y += 2f
        dottedRule()

        // Existing summary and payment details.
        leftText("Subtotal:", normal); rightText(money(subtotal()), right, normal); y += 11f
        leftText("Discount:", normal); rightText(money(discount), right, normal); y += 11f
        if (gstEnabled) {
            leftText("GST (${gstPercent}%):", normal)
            rightText(money(taxable() * gstPercent / 100.0), right, normal)
            y += 11f
        }
        dottedRule()
        val totalPaint = Paint(bold).apply { textSize = 9.2f }
        leftText("TOTAL AMOUNT:", totalPaint)
        rightText(money(total()), right, totalPaint)
        y += 15f
        leftText("Payment: $paymentMode", normal)
        y += 11f
        dottedRule()

        // Thank-you message centered at the bottom.
        centered("Thank you for shopping!", bold)
        y += 11f
        centered("Please visit again.", normal)

        doc.finishPage(page)
        val dir = File(cacheDir, "invoices").apply { mkdirs() }
        val file = File(dir, "$invoiceNo.pdf")
        FileOutputStream(file).use { doc.writeTo(it) }
        doc.close()
        return file
    }
    private fun wrapText(s: String, paint: Paint, maxWidth: Float): List<String> {
        if (paint.measureText(s) <= maxWidth) return listOf(s)
        val out = mutableListOf<String>(); var current = ""
        s.split(" ").forEach { word ->
            val next = if (current.isEmpty()) word else "$current $word"
            if (paint.measureText(next) > maxWidth && current.isNotEmpty()) { out += current; current = word } else current = next
        }
        if (current.isNotEmpty()) out += current
        return out
    }

    private fun sharePdf(file: File, invoiceNo: String) {
        try {
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "application/pdf"; putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "Gulati Footwear bill $invoiceNo")
                putExtra(Intent.EXTRA_TEXT, "Thank you for shopping at Gulati Footwear.")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(intent, "Share bill PDF"))
        } catch (e: Exception) { toast("Could not share PDF: ${e.message}") }
    }

    private fun historyScreen() {
        baseScreen("Bill history")
        lifecycleScope.launch {
            val invoices = withContext(Dispatchers.IO) { dao.allInvoices() }
            if (invoices.isEmpty()) body.addView(label("No bills created yet."))
            invoices.forEach { inv ->
                val c = card()
                c.addView(label(inv.invoiceNo, 16f))
                c.addView(label("${SimpleDateFormat("dd-MM-yyyy HH:mm", Locale.getDefault()).format(Date(inv.createdAt))}\n${inv.customerName.ifBlank { "Walk-in customer" }} • ${money(inv.total)} • ${inv.paymentMode}", 13f))
                val share = TextView(this@MainActivity).apply {
                    text = "Share / open PDF"; setTextColor(GREEN); setPadding(0, 8, 0, 5)
                    setOnClickListener { val f = File(inv.pdfPath); if (f.exists()) sharePdf(f, inv.invoiceNo) else toast("PDF file is unavailable") }
                }
                c.addView(share)
                val actions = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.HORIZONTAL }
                actions.addView(TextView(this@MainActivity).apply { text = "Edit bill"; setTextColor(GREEN); setPadding(0, 8, 22, 5); setOnClickListener { editBill(inv) } })
                actions.addView(TextView(this@MainActivity).apply { text = "Delete bill"; setTextColor(Color.RED); setPadding(8, 8, 8, 5); setOnClickListener {
                    AlertDialog.Builder(this@MainActivity).setTitle("Delete bill?")
                        .setMessage("Delete ${inv.invoiceNo}? Sold quantities will be returned to inventory.")
                        .setNegativeButton("Cancel", null).setPositiveButton("Delete") { _, _ ->
                            lifecycleScope.launch { withContext(Dispatchers.IO) { dao.removeInvoiceAndRestoreStock(inv.id) }; toast("Bill deleted and stock restored"); historyScreen() }
                        }.show()
                } })
                c.addView(actions)
            }
        }
    }

    private fun wholesalerScreen() {
        baseScreen("Wholesaler accounts")
        button("+ Add wholesaler", { addWholesalerDialog() })
        lifecycleScope.launch {
            val suppliers = withContext(Dispatchers.IO) { dao.allWholesalers() }
            val purchaseTotal = withContext(Dispatchers.IO) { dao.totalWholesalerPurchases() }
            val paidTotal = withContext(Dispatchers.IO) { dao.totalWholesalerPayments() }
            statCard("TOTAL OUTSTANDING TO ALL WHOLESALERS", money(purchaseTotal - paidTotal), "Total bills ${money(purchaseTotal)} • Paid ${money(paidTotal)}")
            if (suppliers.isEmpty()) body.addView(label("No wholesaler added yet. Tap Add wholesaler to begin."))
            suppliers.forEach { supplier ->
                val purchased = withContext(Dispatchers.IO) { dao.wholesalerPurchased(supplier.id) }
                val paid = withContext(Dispatchers.IO) { dao.wholesalerPaid(supplier.id) }
                val c = card()
                c.addView(label(supplier.name, 18f))
                if (supplier.phone.isNotBlank()) c.addView(label("Phone: " + supplier.phone, 13f))
                c.addView(label("Bills: ${money(purchased)}\nPaid: ${money(paid)}\nBalance due: ${money(purchased-paid)}", 15f))
                val actions = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
                actions.addView(Button(this@MainActivity).apply { text = "Add purchase"; setOnClickListener { supplierEntryDialog(supplier, true) } })
                actions.addView(Button(this@MainActivity).apply { text = "Record payment"; setOnClickListener { supplierEntryDialog(supplier, false) } })
                actions.addView(Button(this@MainActivity).apply { text = "Ledger"; setOnClickListener { wholesalerLedger(supplier) } })
                c.addView(actions)
            }
        }
    }

    private fun addWholesalerDialog() {
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(20, 8, 20, 4) }
        val name = field("Wholesaler / supplier name")
        val phone = field("Phone number (optional)", "", InputType.TYPE_CLASS_PHONE)
        val note = field("Address or note (optional)")
        panel.addView(name); panel.addView(phone); panel.addView(note)
        val dialog = AlertDialog.Builder(this).setTitle("Add wholesaler").setView(panel).setNegativeButton("Cancel", null).setPositiveButton("Save", null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                if (name.text.toString().trim().isEmpty()) { name.error = "Enter wholesaler name"; return@setOnClickListener }
                lifecycleScope.launch { withContext(Dispatchers.IO) { dao.addWholesaler(Wholesaler(name=name.text.toString().trim(), phone=phone.text.toString().trim(), note=note.text.toString().trim())) }; dialog.dismiss(); wholesalerScreen() }
            }
        }
        dialog.show()
    }

    private fun supplierEntryDialog(supplier: Wholesaler, purchase: Boolean) {
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(20, 8, 20, 4) }
        val dateFmt = SimpleDateFormat("dd-MM-yyyy", Locale.getDefault())
        var selected = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY,0); set(Calendar.MINUTE,0); set(Calendar.SECOND,0); set(Calendar.MILLISECOND,0) }
        val dateLabel = label("Date: " + dateFmt.format(selected.time), 15f)
        val dateButton = Button(this).apply { text = "Select date"; setOnClickListener {
            DatePickerDialog(this@MainActivity, { _, y, m, d -> selected = Calendar.getInstance().apply { set(y,m,d,0,0,0); set(Calendar.MILLISECOND,0) }; dateLabel.text = "Date: " + dateFmt.format(selected.time) },
                selected.get(Calendar.YEAR), selected.get(Calendar.MONTH), selected.get(Calendar.DAY_OF_MONTH)).show()
        } }
        val amount = field(if (purchase) "Purchase bill amount (₹)" else "Payment amount (₹)", "", InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
        val billNo = field("Bill / invoice number (optional)")
        val note = field("Note (optional)")
        panel.addView(dateButton); panel.addView(dateLabel); panel.addView(amount)
        if (purchase) panel.addView(billNo)
        panel.addView(note)
        val selectedPhotos = mutableListOf<Uri>()
        if (purchase) {
            panel.addView(label("Bill photos (up to 3)", 14f))
            val addPhotos = Button(this).apply { text = "＋ Upload bill photos" }
            val preview = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            supplierPhotoSelection = selectedPhotos
            supplierPhotoPreview = preview
            addPhotos.setOnClickListener {
                if (selectedPhotos.size >= 3) { toast("Maximum 3 photos per bill"); return@setOnClickListener }
                supplierBillPhotoPicker.launch(arrayOf("image/*"))
            }
            panel.addView(addPhotos); panel.addView(preview)
        }
        val dialog = AlertDialog.Builder(this).setTitle(if (purchase) "Purchase from ${supplier.name}" else "Payment to ${supplier.name}")
            .setView(panel).setNegativeButton("Cancel", null).setPositiveButton("Save", null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val value = amount.text.toString().toDoubleOrNull()
                if (value == null || value <= 0.0) { amount.error = "Enter a valid amount"; return@setOnClickListener }
                lifecycleScope.launch {
                    withContext(Dispatchers.IO) {
                        if (purchase) {
                            val purchaseId = dao.addWholesalerPurchase(WholesalerPurchase(wholesalerId=supplier.id, purchaseDate=selected.timeInMillis, billAmount=value, billNumber=billNo.text.toString().trim(), note=note.text.toString().trim()))
                            val saved = saveSupplierBillPhotos(purchaseId, selectedPhotos)
                            if (saved.isNotEmpty()) dao.updateWholesalerPurchase(WholesalerPurchase(id=purchaseId, wholesalerId=supplier.id, purchaseDate=selected.timeInMillis, billAmount=value, billNumber=billNo.text.toString().trim(), note=note.text.toString().trim(), photoPathsJson=JSONArray(saved).toString()))
                        } else dao.addWholesalerPayment(WholesalerPayment(wholesalerId=supplier.id, paymentDate=selected.timeInMillis, amount=value, note=note.text.toString().trim()))
                    }
                    supplierPhotoSelection = null; supplierPhotoPreview = null
                    dialog.dismiss(); toast(if (purchase) "Purchase bill saved" else "Payment recorded"); wholesalerScreen()
                }
            }
        }
        dialog.setOnDismissListener { supplierPhotoSelection = null; supplierPhotoPreview = null }
        dialog.show()
    }

    private fun wholesalerLedger(supplier: Wholesaler) {
        baseScreen("${supplier.name} • Ledger")
        lifecycleScope.launch {
            val purchases = withContext(Dispatchers.IO) { dao.wholesalerPurchases(supplier.id) }
            val payments = withContext(Dispatchers.IO) { dao.wholesalerPayments(supplier.id) }
            val purchased = purchases.sumOf { it.billAmount }; val paid = payments.sumOf { it.amount }
            statCard("CURRENT BALANCE", money(purchased-paid), "Purchases ${money(purchased)} • Payments ${money(paid)}")
            button("＋ Record purchase", { supplierEntryDialog(supplier, true) }, false)
            button("＋ Record payment", { supplierEntryDialog(supplier, false) }, false)
            val rows = (purchases.map { Triple(it.purchaseDate, "Purchase • " + (it.billNumber.ifBlank { "Bill" }), it.billAmount) } +
                payments.map { Triple(it.paymentDate, "Payment", -it.amount) }).sortedByDescending { it.first }
            if (rows.isEmpty()) body.addView(label("No entries recorded for this wholesaler."))
            purchases.filter { it.photoPathsJson != "[]" && it.photoPathsJson.isNotBlank() }.forEach { purchase ->
                val paths = try { JSONArray(purchase.photoPathsJson) } catch (_: Exception) { JSONArray() }
                if (paths.length() > 0) {
                    val photoCard = card()
                    photoCard.addView(label("Bill photos • " + (purchase.billNumber.ifBlank { "Purchase bill" }), 13f))
                    val photoRow = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
                    for (p in 0 until paths.length()) {
                        val path = paths.optString(p)
                        if (path.isNotBlank() && File(path).isFile) photoRow.addView(ImageView(this@MainActivity).apply {
                            setImageURI(Uri.fromFile(File(path))); scaleType = ImageView.ScaleType.CENTER_CROP
                            layoutParams = LinearLayout.LayoutParams(100, 100).apply { rightMargin = 8 }
                            setOnClickListener { showProductPhoto(path) }
                        })
                    }
                    photoCard.addView(photoRow)
                }
            }
            rows.forEach { row ->
                val c = card()
                c.addView(label(SimpleDateFormat("dd MMM yyyy", Locale.getDefault()).format(Date(row.first)), 12f))
                c.addView(label(row.second, 15f))
                c.addView(label(if (row.third >= 0) "Bill: ${money(row.third)}" else "Paid: ${money(-row.third)}", 14f))
            }
        }
    }


    private fun hosieryAccountsScreen() {
        baseScreen("Hosiery business accounts")
        lifecycleScope.launch {
            val factoryBills = withContext(Dispatchers.IO) { dao.totalHosieryFactoryBills() }
            val factoryPaid = withContext(Dispatchers.IO) { dao.totalHosieryFactoryPayments() }
            val sales = withContext(Dispatchers.IO) { dao.totalHosierySales() }
            val collected = withContext(Dispatchers.IO) { dao.totalHosieryCollections() }
            statCard("TOTAL PAYABLE TO CLOTH FACTORIES", money(factoryBills-factoryPaid), "Bills ${money(factoryBills)} • Paid ${money(factoryPaid)}")
            statCard("TOTAL RECEIVABLE FROM HOSIERY WHOLESALERS", money(sales-collected), "Sales ${money(sales)} • Collected ${money(collected)}")
        }
        button("🏭  Factory accounts • Cloth purchases", { hosieryFactoryScreen() })
        button("🧦  Wholesaler accounts • Finished-product sales", { hosieryBuyerScreen() })
        body.addView(label("These accounts are separate from the footwear wholesaler accounts.", 12f))
    }

    private fun addHosieryPartyDialog(factory: Boolean) {
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(20,8,20,4) }
        val name = field(if(factory) "Factory name" else "Hosiery wholesaler name")
        val phone = field("Phone number (optional)", "", InputType.TYPE_CLASS_PHONE)
        val note = field("Address / note (optional)")
        panel.addView(name); panel.addView(phone); panel.addView(note)
        val dialog = AlertDialog.Builder(this).setTitle(if(factory) "Add cloth factory" else "Add hosiery wholesaler").setView(panel).setNegativeButton("Cancel",null).setPositiveButton("Save",null).create()
        dialog.setOnShowListener { dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val n=name.text.toString().trim()
            if(n.isEmpty()){name.error="Enter name";return@setOnClickListener}
            lifecycleScope.launch { withContext(Dispatchers.IO) {
                if(factory) dao.addHosieryFactory(HosieryFactory(name=n,phone=phone.text.toString().trim(),note=note.text.toString().trim()))
                else dao.addHosieryBuyer(HosieryBuyer(name=n,phone=phone.text.toString().trim(),note=note.text.toString().trim()))
            }; dialog.dismiss(); if(factory) hosieryFactoryScreen() else hosieryBuyerScreen() }
        } }
        dialog.show()
    }

    private fun hosieryFactoryScreen() {
        baseScreen("Hosiery • Factory accounts", { hosieryAccountsScreen() })
        button("+ Add cloth factory", { addHosieryPartyDialog(true) })
        lifecycleScope.launch {
            val factories=withContext(Dispatchers.IO){dao.allHosieryFactories()}
            val billed=withContext(Dispatchers.IO){dao.totalHosieryFactoryBills()}
            val paid=withContext(Dispatchers.IO){dao.totalHosieryFactoryPayments()}
            statCard("TOTAL BALANCE PAYABLE TO FACTORIES",money(billed-paid),"Cloth bills ${money(billed)} • Payments made ${money(paid)}")
            if(factories.isEmpty()) body.addView(label("No factories added yet."))
            factories.forEach { f ->
                val b=withContext(Dispatchers.IO){dao.hosieryFactoryBilled(f.id)}
                val p=withContext(Dispatchers.IO){dao.hosieryFactoryPaid(f.id)}
                val c=card(); c.addView(label(f.name,18f))
                if(f.phone.isNotBlank()) c.addView(label("Phone: "+f.phone,13f))
                c.addView(label("Cloth bills: ${money(b)}\nPaid: ${money(p)}\nBalance payable: ${money(b-p)}",15f))
                val row=LinearLayout(this@MainActivity).apply{orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER}
                row.addView(Button(this@MainActivity).apply{text="Add cloth bill";setOnClickListener{hosieryFactoryEntry(f,true)}})
                row.addView(Button(this@MainActivity).apply{text="Record payment";setOnClickListener{hosieryFactoryEntry(f,false)}})
                row.addView(Button(this@MainActivity).apply{text="Ledger";setOnClickListener{hosieryFactoryLedger(f)}})
                c.addView(row)
            }
        }
    }

    private fun hosieryFactoryEntry(f:HosieryFactory,bill:Boolean) {
        hosieryEntryDialog(f.name,bill,"Cloth purchase bill","Payment made to factory") { date,amount,no,note ->
            lifecycleScope.launch { withContext(Dispatchers.IO) {
                if(bill) dao.addHosieryFactoryBill(HosieryFactoryBill(factoryId=f.id,billDate=date,amount=amount,billNumber=no,note=note))
                else dao.addHosieryFactoryPayment(HosieryFactoryPayment(factoryId=f.id,paymentDate=date,amount=amount,note=note))
            }; toast(if(bill) "Factory bill saved" else "Factory payment recorded"); hosieryFactoryScreen() }
        }
    }

    private fun hosieryBuyerScreen() {
        baseScreen("Hosiery • Wholesaler accounts", { hosieryAccountsScreen() })
        button("+ Add hosiery wholesaler", { addHosieryPartyDialog(false) })
        lifecycleScope.launch {
            val buyers=withContext(Dispatchers.IO){dao.allHosieryBuyers()}
            val billed=withContext(Dispatchers.IO){dao.totalHosierySales()}
            val collections=withContext(Dispatchers.IO){buyers.flatMap { dao.hosieryCollections(it.id) }}
            val got=collections.sumOf{it.amount}
            val discounts=collections.sumOf{it.discount}
            statCard("TOTAL SALES AMOUNT",money(billed),"All hosiery sales bills")
            statCard("TOTAL MONEY COLLECTED",money(got),"Actual payments received")
            statCard("TOTAL DISCOUNT ALLOWED",money(discounts),"Discounts given to hosiery wholesalers")
            statCard("TOTAL MONEY TO COLLECT",money(billed-got-discounts),"Sales minus received amount and discount")
            if(buyers.isEmpty()) body.addView(label("No hosiery wholesalers added yet."))
            buyers.forEach { b ->
                val sales=withContext(Dispatchers.IO){dao.hosieryBuyerBilled(b.id)}
                val buyerCollections=withContext(Dispatchers.IO){dao.hosieryCollections(b.id)}
                val gotMoney=buyerCollections.sumOf{it.amount}
                val discountMoney=buyerCollections.sumOf{it.discount}
                val c=card(); c.addView(label(b.name,18f))
                if(b.phone.isNotBlank()) c.addView(label("Phone: "+b.phone,13f))
                c.addView(label("Sales bills: ${money(sales)}\nMoney received: ${money(gotMoney)}\nDiscount: ${money(discountMoney)}\nBalance receivable: ${money(sales-gotMoney-discountMoney)}",15f))
                val row=LinearLayout(this@MainActivity).apply{orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER}
                row.addView(Button(this@MainActivity).apply{text="Add sales bill";setOnClickListener{hosieryBuyerEntry(b,true)}})
                row.addView(Button(this@MainActivity).apply{text="Record collection";setOnClickListener{hosieryBuyerEntry(b,false)}})
                row.addView(Button(this@MainActivity).apply{text="Ledger";setOnClickListener{hosieryBuyerLedger(b)}})
                c.addView(row)
            }
        }
    }

    private fun hosieryBuyerEntry(b:HosieryBuyer,bill:Boolean) {
        if(!bill) {
            hosieryCollectionDialog(b.name) { date,received,discount,note ->
                lifecycleScope.launch { withContext(Dispatchers.IO) {
                    dao.addHosieryCollection(HosieryCollection(buyerId=b.id,collectionDate=date,amount=received,discount=discount,note=note))
                }; toast("Collection and discount recorded"); hosieryBuyerScreen() }
            }
            return
        }
        hosieryEntryDialog(b.name,true,"Finished-product sales bill","") { date,amount,no,note ->
            lifecycleScope.launch { withContext(Dispatchers.IO) {
                dao.addHosierySale(HosierySale(buyerId=b.id,billDate=date,amount=amount,billNumber=no,note=note))
            }; toast("Sales bill saved"); hosieryBuyerScreen() }
        }
    }

    private fun hosieryCollectionDialog(
        party:String, initialDate:Long?=null, initialReceived:Double?=null,
        initialDiscount:Double=0.0, initialNote:String="", onSave:(Long,Double,Double,String)->Unit
    ) {
        val panel=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(20,8,20,4)}
        val fmt=SimpleDateFormat("dd-MM-yyyy",Locale.getDefault())
        var selected=Calendar.getInstance().apply{
            if(initialDate!=null) timeInMillis=initialDate
            else { set(Calendar.HOUR_OF_DAY,0);set(Calendar.MINUTE,0);set(Calendar.SECOND,0);set(Calendar.MILLISECOND,0) }
        }
        val dateText=label("Date: "+fmt.format(selected.time),15f)
        panel.addView(Button(this).apply{text="Select date";setOnClickListener{
            DatePickerDialog(this@MainActivity,{_,y,m,d->selected=Calendar.getInstance().apply{set(y,m,d,0,0,0);set(Calendar.MILLISECOND,0)};dateText.text="Date: "+fmt.format(selected.time)},selected.get(Calendar.YEAR),selected.get(Calendar.MONTH),selected.get(Calendar.DAY_OF_MONTH)).show()
        }})
        panel.addView(dateText)
        val received=field("Amount received (₹)",initialReceived?.toString() ?: "",InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
        val discount=field("Discount amount (₹)",if(initialDiscount>0) initialDiscount.toString() else "0",InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
        val note=field("Note (optional)",initialNote)
        panel.addView(received);panel.addView(discount);panel.addView(note)
        val dlg=AlertDialog.Builder(this).setTitle("Record collection • "+party).setView(panel).setNegativeButton("Cancel",null).setPositiveButton("Save",null).create()
        dlg.setOnShowListener{dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener{
            val cash=received.text.toString().toDoubleOrNull()
            val disc=discount.text.toString().toDoubleOrNull() ?: 0.0
            if(cash==null||cash<0){received.error="Enter a valid received amount";return@setOnClickListener}
            if(cash<=0 && disc<=0){received.error="Enter received amount or discount";return@setOnClickListener}
            if(disc<0){discount.error="Discount cannot be negative";return@setOnClickListener}
            dlg.dismiss();onSave(selected.timeInMillis,cash,disc,note.text.toString().trim())
        }}
        dlg.show()
    }

    private fun hosieryEntryDialog(
        party:String,bill:Boolean,billTitle:String,paymentTitle:String,
        initialDate:Long? = null,initialAmount:Double? = null,initialNumber:String = "",initialNote:String = "",
        onSave:(Long,Double,String,String)->Unit
    ) {
        val panel=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(20,8,20,4)}
        val fmt=SimpleDateFormat("dd-MM-yyyy",Locale.getDefault())
        var selected=Calendar.getInstance().apply{
            if(initialDate!=null) timeInMillis=initialDate
            else { set(Calendar.HOUR_OF_DAY,0);set(Calendar.MINUTE,0);set(Calendar.SECOND,0);set(Calendar.MILLISECOND,0) }
        }
        val dateText=label("Date: "+fmt.format(selected.time),15f)
        panel.addView(Button(this).apply{text="Select date";setOnClickListener{
            DatePickerDialog(this@MainActivity,{_,y,m,d->selected=Calendar.getInstance().apply{set(y,m,d,0,0,0);set(Calendar.MILLISECOND,0)};dateText.text="Date: "+fmt.format(selected.time)},selected.get(Calendar.YEAR),selected.get(Calendar.MONTH),selected.get(Calendar.DAY_OF_MONTH)).show()
        }})
        panel.addView(dateText)
        val amount=field(if(bill) "Bill amount (₹)" else "Amount received / paid (₹)",initialAmount?.toString() ?: "",InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
        val number=field("Bill / invoice number (optional)",initialNumber)
        val note=field("Note (optional)",initialNote)
        panel.addView(amount);if(bill)panel.addView(number);panel.addView(note)
        val dlg=AlertDialog.Builder(this).setTitle((if(bill)billTitle else paymentTitle)+" • "+party).setView(panel).setNegativeButton("Cancel",null).setPositiveButton("Save",null).create()
        dlg.setOnShowListener{dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener{
            val v=amount.text.toString().toDoubleOrNull()
            if(v==null||v<=0){amount.error="Enter a valid amount";return@setOnClickListener}
            dlg.dismiss();onSave(selected.timeInMillis,v,number.text.toString().trim(),note.text.toString().trim())
        }}
        dlg.show()
    }


    private fun oilChemicalScreen() {
        baseScreen("Gulati Oils and Chemicals")
        lifecycleScope.launch {
            val supplierData=withContext(Dispatchers.IO){dao.allOilSuppliers().map{supplier->Pair(dao.oilPurchases(supplier.id),dao.oilSupplierPayments(supplier.id))}}
            val allPurchases=supplierData.flatMap{it.first}
            val allPayments=supplierData.flatMap{it.second}
            val purchases=allPurchases.sumOf{it.amount}
            val paid=allPayments.sumOf{it.amount}
            val totalRebate=allPayments.sumOf{it.rebateAmount}
            val billPurchase=allPurchases.filter{it.purchaseType=="Bill"}.sumOf{it.amount}
            val cashPurchase=allPurchases.filter{it.purchaseType=="Cash"}.sumOf{it.amount}
            val billPaid=allPayments.filter{it.paymentType=="Bill"}.sumOf{it.amount}
            val cashPaid=allPayments.filter{it.paymentType=="Cash"}.sumOf{it.amount}
            val sales=withContext(Dispatchers.IO){dao.totalOilSales()}
            val collected=withContext(Dispatchers.IO){dao.totalOilCollections()}
            val customerReturns=withContext(Dispatchers.IO){dao.allOilCustomers().flatMap{dao.oilReturns(it.id)}.sumOf{it.amount}}
            statCard("TOTAL CHEMICAL PURCHASES",money(purchases),"Bill "+money(billPurchase)+" • Cash "+money(cashPurchase)+" • Paid "+money(paid)+" • Rebate "+money(totalRebate)+" • Balance "+money(purchases-paid+totalRebate))
            statCard("SUPPLIER PAYMENTS BY TYPE",money(paid),"Bill payment "+money(billPaid)+" • Cash payment "+money(cashPaid))
            statCard("TOTAL CHEMICAL SALES",money(sales),"Returns "+money(customerReturns)+" • Received "+money(collected)+" • Receivable "+money(sales-customerReturns-collected))
        }
        button("📦  Purchase accounts • Chemical suppliers",{oilSupplierScreen()})
        button("🧾  Sales accounts • Customers / parties",{oilCustomerScreen()})
        body.addView(label("This business has separate records from Footwear and Hosiery.",12f))
    }

    private fun oilPartyDialog(supplier:Boolean) {
        val panel=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(20,8,20,4)}
        val name=field(if(supplier) "Chemical supplier name" else "Customer / party name")
        val phone=field("Phone number (optional)","",InputType.TYPE_CLASS_PHONE)
        val note=field("Address / note (optional)")
        panel.addView(name);panel.addView(phone);panel.addView(note)
        val dlg=AlertDialog.Builder(this).setTitle(if(supplier) "Add chemical supplier" else "Add customer / party").setView(panel).setNegativeButton("Cancel",null).setPositiveButton("Save",null).create()
        dlg.setOnShowListener{dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener{
            val n=name.text.toString().trim();if(n.isBlank()){name.error="Enter name";return@setOnClickListener}
            lifecycleScope.launch{withContext(Dispatchers.IO){
                if(supplier) dao.addOilSupplier(OilSupplier(name=n,phone=phone.text.toString().trim(),note=note.text.toString().trim()))
                else dao.addOilCustomer(OilCustomer(name=n,phone=phone.text.toString().trim(),note=note.text.toString().trim()))
            };dlg.dismiss();if(supplier)oilSupplierScreen() else oilCustomerScreen()}
        }}
        dlg.show()
    }

    private fun oilSupplierScreen() {
        baseScreen("Oils & Chemicals • Purchases",{oilChemicalScreen()})
        button("+ Add chemical supplier",{oilPartyDialog(true)})
        lifecycleScope.launch {
            val suppliers=withContext(Dispatchers.IO){dao.allOilSuppliers()}
            val allPurchases=withContext(Dispatchers.IO){suppliers.flatMap{dao.oilPurchases(it.id)}}
            val allPayments=withContext(Dispatchers.IO){suppliers.flatMap{dao.oilSupplierPayments(it.id)}}
            val total=allPurchases.sumOf{it.amount}
            val paid=allPayments.sumOf{it.amount}
            val totalRebate=allPayments.sumOf{it.rebateAmount}
            val billTotal=allPurchases.filter{it.purchaseType=="Bill"}.sumOf{it.amount}
            val cashTotal=allPurchases.filter{it.purchaseType=="Cash"}.sumOf{it.amount}
            val billPaid=allPayments.filter{it.paymentType=="Bill"}.sumOf{it.amount}
            val cashPaid=allPayments.filter{it.paymentType=="Cash"}.sumOf{it.amount}
            statCard("TOTAL PURCHASE AMOUNT",money(total),"Bill "+money(billTotal)+" • Cash "+money(cashTotal)+" • Rebate "+money(totalRebate)+" • Balance "+money(total-paid+totalRebate))
            statCard("TOTAL PAYMENTS",money(paid),"Bill payment "+money(billPaid)+" • Cash payment "+money(cashPaid))
            if(suppliers.isEmpty())body.addView(label("No chemical suppliers added yet."))
            suppliers.forEach{v->
                val purchases=withContext(Dispatchers.IO){dao.oilPurchases(v.id)}
                val payments=withContext(Dispatchers.IO){dao.oilSupplierPayments(v.id)}
                val billPurchase=purchases.filter{it.purchaseType=="Bill"}.sumOf{it.amount}
                val cashPurchase=purchases.filter{it.purchaseType=="Cash"}.sumOf{it.amount}
                val billPaid=payments.filter{it.paymentType=="Bill"}.sumOf{it.amount}
                val cashPaid=payments.filter{it.paymentType=="Cash"}.sumOf{it.amount}
                val linkedCustomer=withContext(Dispatchers.IO){dao.allOilCustomers().firstOrNull{it.name.trim().equals(v.name.trim(),true)}}
                val linkedSales=if(linkedCustomer==null) emptyList() else withContext(Dispatchers.IO){dao.oilSales(linkedCustomer.id)}
                val linkedReturns=if(linkedCustomer==null) emptyList() else withContext(Dispatchers.IO){dao.oilReturns(linkedCustomer.id)}
                val linkedCollections=if(linkedCustomer==null) emptyList() else withContext(Dispatchers.IO){dao.oilCollections(linkedCustomer.id)}
                val billRebate=payments.sumOf{it.rebateAmount}
                val billNet=billPurchase-billPaid+billRebate-linkedSales.filter{it.saleType=="Bill"}.sumOf{it.amount}+linkedReturns.filter{it.returnType=="Bill"}.sumOf{it.amount}+linkedCollections.filter{it.collectionType=="Bill"}.sumOf{it.amount}
                val cashNet=cashPurchase-cashPaid-linkedSales.filter{it.saleType=="Cash"}.sumOf{it.amount}+linkedReturns.filter{it.returnType=="Cash"}.sumOf{it.amount}+linkedCollections.filter{it.collectionType=="Cash"}.sumOf{it.amount}
                val c=card();c.addView(label(v.name,18f));if(v.phone.isNotBlank())c.addView(label("Phone: "+v.phone,13f))
                c.addView(label("Bill purchase: "+money(billPurchase)+"\nCash purchase: "+money(cashPurchase)+"\nBill net balance: "+money(kotlin.math.abs(billNet))+" ("+(if(billNet>=0)"Payable" else "Receivable")+")\nCash net balance: "+money(kotlin.math.abs(cashNet))+" ("+(if(cashNet>=0)"Payable" else "Receivable")+")\nCombined net balance: "+money(kotlin.math.abs(billNet+cashNet))+" ("+(if(billNet+cashNet>=0)"Payable" else "Receivable")+")",14f))
                val firstRow=LinearLayout(this@MainActivity).apply{orientation=LinearLayout.HORIZONTAL}
                firstRow.addView(Button(this@MainActivity).apply{text="Add purchase";setOnClickListener{oilSupplierEntry(v,true)}},LinearLayout.LayoutParams(0,-2,1f))
                firstRow.addView(Button(this@MainActivity).apply{text="Record payment";setOnClickListener{oilSupplierEntry(v,false)}},LinearLayout.LayoutParams(0,-2,1f))
                val secondRow=LinearLayout(this@MainActivity).apply{orientation=LinearLayout.HORIZONTAL}
                secondRow.addView(Button(this@MainActivity).apply{text="Sell item";setOnClickListener{oilSellToSupplier(v)}},LinearLayout.LayoutParams(-1,-2))
                c.addView(firstRow)
                c.addView(secondRow)
                if(payments.isNotEmpty()){
                    c.addView(label("PAYMENT RECORDS",15f))
                    payments.sortedByDescending{it.paymentDate}.forEach{p->
                        val paymentRow=LinearLayout(this@MainActivity).apply{orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL}
                        val paymentDetails=LinearLayout(this@MainActivity).apply{orientation=LinearLayout.VERTICAL}
                        paymentDetails.addView(label(SimpleDateFormat("dd MMM yyyy",Locale.getDefault()).format(Date(p.paymentDate)),12f))
                        paymentDetails.addView(label(p.paymentType+" payment: "+money(p.amount)+(if(p.rebateAmount>0.0)" • Rebate: "+money(p.rebateAmount) else ""),13f))
                        paymentRow.addView(paymentDetails,LinearLayout.LayoutParams(0,-2,1f))
                        val editPayment=Button(this@MainActivity).apply{text="Edit";textSize=11f;minWidth=0;minimumWidth=0;setPadding(8,4,8,4);setOnClickListener{oilSupplierEditEntry(v,false,p.paymentDate,p.amount,"",p.note,p.paymentType,p.rebateAmount){date,amount,_,note,type,rebate->lifecycleScope.launch{withContext(Dispatchers.IO){dao.updateOilSupplierPayment(p.copy(paymentDate=date,amount=amount,note=note,paymentType=type,rebateAmount=rebate))};toast("Payment updated");oilSupplierScreen()}}}}
                        val deletePayment=Button(this@MainActivity).apply{text="Delete";textSize=11f;minWidth=0;minimumWidth=0;setPadding(8,4,8,4);setTextColor(Color.RED);setOnClickListener{AlertDialog.Builder(this@MainActivity).setMessage("Delete this supplier payment?").setNegativeButton("No",null).setPositiveButton("Yes"){_,_->lifecycleScope.launch{withContext(Dispatchers.IO){dao.deleteOilSupplierPayment(p.id)};toast("Payment deleted");oilSupplierScreen()}}.show()}}
                        paymentRow.addView(editPayment,LinearLayout.LayoutParams(-2,-2).apply{leftMargin=4})
                        paymentRow.addView(deletePayment,LinearLayout.LayoutParams(-2,-2).apply{leftMargin=4})
                        c.addView(paymentRow,LinearLayout.LayoutParams(-1,-2))
                    }
                }
            }
        }
    }

    private fun oilSupplierEntry(v:OilSupplier,bill:Boolean) {
        val panel=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(20,8,20,4)}
        val category=Spinner(this)
        category.adapter=ArrayAdapter(this,android.R.layout.simple_spinner_dropdown_item,if(bill) listOf("Bill purchase","Cash purchase") else listOf("Bill payment","Cash payment"))
        val fmt=SimpleDateFormat("dd-MM-yyyy",Locale.getDefault())
        var selected=Calendar.getInstance().apply{set(Calendar.HOUR_OF_DAY,0);set(Calendar.MINUTE,0);set(Calendar.SECOND,0);set(Calendar.MILLISECOND,0)}
        val dateText=label("Date: "+fmt.format(selected.time),15f)
        panel.addView(Button(this).apply{text="Select date";setOnClickListener{DatePickerDialog(this@MainActivity,{_,y,mo,day->selected=Calendar.getInstance().apply{set(y,mo,day,0,0,0);set(Calendar.MILLISECOND,0)};dateText.text="Date: "+fmt.format(selected.time)},selected.get(Calendar.YEAR),selected.get(Calendar.MONTH),selected.get(Calendar.DAY_OF_MONTH)).show()}})
        panel.addView(dateText);panel.addView(label(if(bill)"Purchase type" else "Payment type"));panel.addView(category)
        val amount=field(if(bill)"Purchase amount before GST (₹)" else "Payment amount (₹)","",InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
        val rebate=field("Rebate amount (₹)","0",InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
        val gst=field("GST percentage (%)","0",InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
        val gstPreview=label("",14f)
        val number=field("Bill / invoice number (optional)");val note=field("Note (optional)")
        panel.addView(amount)
        if(bill){panel.addView(gst);panel.addView(gstPreview);panel.addView(number)} else panel.addView(rebate)
        panel.addView(note)
        fun refreshPurchaseGst(){
            val showGst=bill && category.selectedItemPosition==0
            gst.visibility=if(showGst)View.VISIBLE else View.GONE
            gstPreview.visibility=if(showGst)View.VISIBLE else View.GONE
            val base=amount.text.toString().toDoubleOrNull()?:0.0
            val rate=gst.text.toString().toDoubleOrNull()?:0.0
            gstPreview.text="GST amount: "+money(base*rate/100.0)+"\\nFinal purchase amount (including GST): "+money(base+base*rate/100.0)
        }
        category.onItemSelectedListener=object:android.widget.AdapterView.OnItemSelectedListener{
            override fun onNothingSelected(parent:android.widget.AdapterView<*>?){}
            override fun onItemSelected(parent:android.widget.AdapterView<*>?,view:View?,position:Int,id:Long){refreshPurchaseGst()}
        }
        val gstWatcher=object:TextWatcher{
            override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int){}
            override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int){refreshPurchaseGst()}
            override fun afterTextChanged(s:Editable?){}
        }
        amount.addTextChangedListener(gstWatcher);gst.addTextChangedListener(gstWatcher)
        val dlg=AlertDialog.Builder(this).setTitle(if(bill)"Add chemical purchase • "+v.name else "Record supplier payment • "+v.name).setView(panel).setNegativeButton("Cancel",null).setPositiveButton("Save",null).create()
        dlg.setOnShowListener{refreshPurchaseGst();dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener{
            val base=amount.text.toString().toDoubleOrNull()
            if(base==null||base<=0){amount.error="Enter valid amount";return@setOnClickListener}
            val type=if(category.selectedItemPosition==0)"Bill" else "Cash"
            val rate=if(bill && type=="Bill")gst.text.toString().toDoubleOrNull()?:0.0 else 0.0
            if(rate<0||rate>100){gst.error="Enter GST between 0 and 100";return@setOnClickListener}
            val finalAmount=if(bill && type=="Bill")base+(base*rate/100.0) else base
            val rebateValue=if(!bill)rebate.text.toString().toDoubleOrNull()?:0.0 else 0.0
            if(rebateValue<0){rebate.error="Enter a valid rebate amount";return@setOnClickListener}
            dlg.dismiss()
            lifecycleScope.launch{withContext(Dispatchers.IO){
                if(bill)dao.addOilPurchase(OilPurchase(supplierId=v.id,purchaseDate=selected.timeInMillis,amount=finalAmount,billNumber=number.text.toString().trim(),note=note.text.toString().trim(),purchaseType=type))
                else dao.addOilSupplierPayment(OilSupplierPayment(supplierId=v.id,paymentDate=selected.timeInMillis,amount=finalAmount,note=note.text.toString().trim(),paymentType=type,rebateAmount=rebateValue))
            };toast(if(bill)"$type purchase saved. Final amount: "+money(finalAmount) else "$type payment recorded");oilSupplierScreen()}
        }}
        dlg.show()
    }

    private fun oilCustomerScreen() {
        baseScreen("Oils & Chemicals • Sales",{oilChemicalScreen()})
        button("+ Add customer / party",{oilPartyDialog(false)})
        lifecycleScope.launch {
            val customers=withContext(Dispatchers.IO){dao.allOilCustomers()}
            val total=withContext(Dispatchers.IO){dao.totalOilSales()}
            val collected=withContext(Dispatchers.IO){dao.totalOilCollections()}
            val allReturns=withContext(Dispatchers.IO){customers.flatMap{dao.oilReturns(it.id)}}
            val returned=allReturns.sumOf{it.amount}
            statCard("TOTAL SALES AMOUNT",money(total),"All chemical sales bills")
            statCard("TOTAL CUSTOMER RETURNS",money(returned),"Bill returns "+money(allReturns.filter{it.returnType=="Bill"}.sumOf{it.amount})+" • Cash returns "+money(allReturns.filter{it.returnType=="Cash"}.sumOf{it.amount}))
            statCard("TOTAL MONEY RECEIVED",money(collected),"Collections from customers")
            statCard("TOTAL BALANCE TO COLLECT",money(total-returned-collected),"Sales minus returns and received amount")
            if(customers.isEmpty())body.addView(label("No customers added yet."))
            customers.forEach{v->
                val sales=withContext(Dispatchers.IO){dao.oilCustomerSold(v.id)}
                val received=withContext(Dispatchers.IO){dao.oilCustomerCollected(v.id)}
                val bills=withContext(Dispatchers.IO){dao.oilSales(v.id)}
                val cash=bills.filter{it.saleType=="Cash"}.sumOf{it.amount}
                val credit=bills.filter{it.saleType!="Cash"}.sumOf{it.amount}
                val collections=withContext(Dispatchers.IO){dao.oilCollections(v.id)}
                val returns=withContext(Dispatchers.IO){dao.oilReturns(v.id)}
                val cashGot=collections.filter{it.collectionType=="Cash"}.sumOf{it.amount}
                val billGot=collections.filter{it.collectionType=="Bill"}.sumOf{it.amount}
                val cashReturn=returns.filter{it.returnType=="Cash"}.sumOf{it.amount}
                val billReturn=returns.filter{it.returnType=="Bill"}.sumOf{it.amount}
                val c=card();c.addView(label(v.name,18f));if(v.phone.isNotBlank())c.addView(label("Phone: "+v.phone,13f))
                c.addView(label("Total sales: "+money(sales)+"\nCash-category sales: "+money(cash)+"\nBill-category sales: "+money(credit)+"\nBill returns: "+money(billReturn)+"\nCash returns: "+money(cashReturn)+"\nCash collections: "+money(cashGot)+"\nBill collections: "+money(billGot)+"\nTotal received: "+money(received)+"\nBalance receivable: "+money(sales-returns.sumOf{it.amount}-received),14f))
                val row=LinearLayout(this@MainActivity).apply{orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER}
                row.addView(Button(this@MainActivity).apply{text="Add sales bill";setOnClickListener{oilCustomerEntry(v,true)}})
                row.addView(Button(this@MainActivity).apply{text="Record collection";setOnClickListener{oilCustomerEntry(v,false)}})
                row.addView(Button(this@MainActivity).apply{text="Ledger";setOnClickListener{oilCustomerLedger(v)}})
                c.addView(row)
                c.addView(Button(this@MainActivity).apply{text="↩ Record customer return";setOnClickListener{oilReturnEntry(v)}})
            }
        }
    }

    private fun oilCustomerEntry(v:OilCustomer,bill:Boolean) {
        val panel=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(20,8,20,4)}
        val mode=Spinner(this)
        mode.adapter=ArrayAdapter(this,android.R.layout.simple_spinner_dropdown_item,if(bill) listOf("Bill","Cash (without bill)") else listOf("Cash collection","Bill collection"))
        val fmt=SimpleDateFormat("dd-MM-yyyy",Locale.getDefault())
        var selected=Calendar.getInstance().apply{set(Calendar.HOUR_OF_DAY,0);set(Calendar.MINUTE,0);set(Calendar.SECOND,0);set(Calendar.MILLISECOND,0)}
        val dateText=label("Date: "+fmt.format(selected.time),15f)
        panel.addView(Button(this).apply{text="Select date";setOnClickListener{DatePickerDialog(this@MainActivity,{_,y,mo,day->selected=Calendar.getInstance().apply{set(y,mo,day,0,0,0);set(Calendar.MILLISECOND,0)};dateText.text="Date: "+fmt.format(selected.time)},selected.get(Calendar.YEAR),selected.get(Calendar.MONTH),selected.get(Calendar.DAY_OF_MONTH)).show()}})
        panel.addView(dateText)
        val amount=field(if(bill)"Sales amount (₹)" else "Collection amount (₹)","",InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
        val number=field("Bill / invoice number (optional)");val note=field("Note (optional)")
        panel.addView(label(if(bill)"Sale category" else "Collection category"))
        panel.addView(mode);panel.addView(amount);if(bill)panel.addView(number);panel.addView(note)
        val dlg=AlertDialog.Builder(this).setTitle(if(bill)"Add sales entry • "+v.name else "Record collection • "+v.name).setView(panel).setNegativeButton("Cancel",null).setPositiveButton("Save",null).create()
        dlg.setOnShowListener{dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener{
            val value=amount.text.toString().toDoubleOrNull()
            if(value==null||value<=0){amount.error="Enter valid amount";return@setOnClickListener}
            val category=if(bill){if(mode.selectedItemPosition==0)"Bill" else "Cash"}else{if(mode.selectedItemPosition==0)"Cash" else "Bill"}
            dlg.dismiss()
            lifecycleScope.launch{withContext(Dispatchers.IO){
                if(bill) dao.addOilSale(OilSale(customerId=v.id,saleDate=selected.timeInMillis,amount=value,billNumber=number.text.toString().trim(),note=note.text.toString().trim(),saleType=category))
                else dao.addOilCollection(OilCollection(customerId=v.id,collectionDate=selected.timeInMillis,amount=value,note=note.text.toString().trim(),collectionType=category))
            };toast(if(bill)"$category sale saved; balance remains outstanding until collection" else "$category collection recorded");oilCustomerScreen()}
        }}
        dlg.show()
    }

    private fun oilSaleEditEntry(v:OilCustomer,existing:OilSale) {
        val panel=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(20,8,20,4)}
        val category=Spinner(this)
        category.adapter=ArrayAdapter(this,android.R.layout.simple_spinner_dropdown_item,listOf("Bill","Cash (without bill)"))
        category.setSelection(if(existing.saleType=="Cash")1 else 0)
        val fmt=SimpleDateFormat("dd-MM-yyyy",Locale.getDefault())
        var selected=Calendar.getInstance().apply{timeInMillis=existing.saleDate}
        val dateText=label("Date: "+fmt.format(selected.time),15f)
        panel.addView(Button(this).apply{text="Select date";setOnClickListener{DatePickerDialog(this@MainActivity,{_,y,mo,day->selected=Calendar.getInstance().apply{set(y,mo,day,0,0,0);set(Calendar.MILLISECOND,0)};dateText.text="Date: "+fmt.format(selected.time)},selected.get(Calendar.YEAR),selected.get(Calendar.MONTH),selected.get(Calendar.DAY_OF_MONTH)).show()}})
        panel.addView(dateText)
        panel.addView(label("Sale category"));panel.addView(category)
        val amount=field("Sales amount before GST (₹)",existing.amount.toString(),InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
        val gst=field("GST percentage (%)", "0",InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
        val gstPreview=label("",14f)
        val number=field("Bill / invoice number (optional)",existing.billNumber)
        val note=field("Note (optional)",existing.note)
        panel.addView(amount);panel.addView(gst);panel.addView(gstPreview);panel.addView(number);panel.addView(note)
        fun refreshGst() {
            val isBill=category.selectedItemPosition==0
            gst.visibility=if(isBill)View.VISIBLE else View.GONE
            gstPreview.visibility=if(isBill)View.VISIBLE else View.GONE
            val base=amount.text.toString().toDoubleOrNull()?:0.0
            val rate=gst.text.toString().toDoubleOrNull()?:0.0
            val tax=base*rate/100.0
            gstPreview.text="GST amount: "+money(tax)+"\nFinal bill amount (including GST): "+money(base+tax)
        }
        category.onItemSelectedListener=object:android.widget.AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent:android.widget.AdapterView<*>?) {}
            override fun onItemSelected(parent:android.widget.AdapterView<*>?,view:View?,position:Int,id:Long) { refreshGst() }
        }
        val watcher=object:TextWatcher {
            override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int) {}
            override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int) { refreshGst() }
            override fun afterTextChanged(s:Editable?) {}
        }
        amount.addTextChangedListener(watcher);gst.addTextChangedListener(watcher)
        val dlg=AlertDialog.Builder(this).setTitle("Edit sales entry • "+v.name).setView(panel).setNegativeButton("Cancel",null).setPositiveButton("Save",null).create()
        dlg.setOnShowListener{
            refreshGst()
            dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener{
                val base=amount.text.toString().toDoubleOrNull()
                if(base==null||base<=0){amount.error="Enter valid amount";return@setOnClickListener}
                val type=if(category.selectedItemPosition==0)"Bill" else "Cash"
                val rate=if(type=="Bill")gst.text.toString().toDoubleOrNull()?:0.0 else 0.0
                if(rate<0||rate>100){gst.error="Enter GST between 0 and 100";return@setOnClickListener}
                val finalAmount=if(type=="Bill")base+(base*rate/100.0) else base
                lifecycleScope.launch{withContext(Dispatchers.IO){dao.updateOilSale(existing.copy(saleDate=selected.timeInMillis,amount=finalAmount,billNumber=number.text.toString().trim(),note=note.text.toString().trim(),saleType=type))};dlg.dismiss();toast("$type sale updated. Final amount: "+money(finalAmount));oilCustomerLedger(v)}
            }
        }
        dlg.show()
    }

    private fun oilReturnEntry(v:OilCustomer,existing:OilReturn?=null) {
        val panel=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(20,8,20,4)}
        val category=Spinner(this)
        category.adapter=ArrayAdapter(this,android.R.layout.simple_spinner_dropdown_item,listOf("Bill return","Cash return"))
        category.setSelection(if(existing?.returnType=="Cash")1 else 0)
        val fmt=SimpleDateFormat("dd-MM-yyyy",Locale.getDefault())
        var selected=Calendar.getInstance().apply{timeInMillis=existing?.returnDate?:System.currentTimeMillis()}
        val dateText=label("Date: "+fmt.format(selected.time),15f)
        panel.addView(Button(this).apply{text="Select date";setOnClickListener{DatePickerDialog(this@MainActivity,{_,y,mo,day->selected=Calendar.getInstance().apply{set(y,mo,day,0,0,0);set(Calendar.MILLISECOND,0)};dateText.text="Date: "+fmt.format(selected.time)},selected.get(Calendar.YEAR),selected.get(Calendar.MONTH),selected.get(Calendar.DAY_OF_MONTH)).show()}})
        panel.addView(dateText);panel.addView(label("Return category"));panel.addView(category)
        val amount=field("Return amount (₹)",existing?.amount?.toString()?: "",InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
        val number=field("Original bill / invoice number (optional)",existing?.billNumber?:"")
        val note=field("Return reason / note (optional)",existing?.note?:"")
        panel.addView(amount);panel.addView(number);panel.addView(note)
        val dlg=AlertDialog.Builder(this).setTitle(if(existing==null)"Record customer return • "+v.name else "Edit customer return • "+v.name).setView(panel).setNegativeButton("Cancel",null).setPositiveButton("Save",null).create()
        dlg.setOnShowListener{dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener{
            val value=amount.text.toString().toDoubleOrNull()
            if(value==null||value<=0){amount.error="Enter valid return amount";return@setOnClickListener}
            val type=if(category.selectedItemPosition==0)"Bill" else "Cash"
            val item=OilReturn(id=existing?.id?:0,customerId=v.id,returnDate=selected.timeInMillis,amount=value,billNumber=number.text.toString().trim(),note=note.text.toString().trim(),returnType=type)
            dlg.dismiss()
            lifecycleScope.launch{withContext(Dispatchers.IO){if(existing==null)dao.addOilReturn(item) else dao.updateOilReturn(item)};toast(if(existing==null)"Customer return recorded" else "Customer return updated");oilCustomerLedger(v)}
        }}
        dlg.show()
    }

    private fun oilSellToSupplier(s:OilSupplier) {
        lifecycleScope.launch {
            val customer=withContext(Dispatchers.IO){dao.allOilCustomers().firstOrNull{it.name.trim().equals(s.name.trim(),true)}}
                ?: withContext(Dispatchers.IO){val id=dao.addOilCustomer(OilCustomer(name=s.name,phone=s.phone,note=s.note));OilCustomer(id=id,name=s.name,phone=s.phone,note=s.note)}
            oilCustomerEntry(customer,true)
        }
    }


    private fun oilLedgerSummary(entries:List<Triple<Long,Pair<String,Double>,Boolean>>, debitTitle:String, creditTitle:String) {
        body.addView(label("ACCOUNT LEDGER SUMMARY",17f))
        val horizontal=HorizontalScrollView(this).apply{isHorizontalScrollBarEnabled=true}
        val table=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setBackgroundColor(Color.WHITE)}
        val widths=listOf(104,230,125,125,135)
        fun row(values:List<String>,header:Boolean=false){
            val line=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL}
            values.forEachIndexed{index,value->
                val bg=GradientDrawable().apply{setColor(if(header)Color.rgb(232,238,234) else Color.WHITE);setStroke(1,Color.GRAY)}
                line.addView(TextView(this@MainActivity).apply{text=value;textSize=if(header)12f else 11.5f;setTextColor(Color.BLACK);if(header)setTypeface(null,Typeface.BOLD);gravity=if(index==1)Gravity.CENTER_VERTICAL or Gravity.START else Gravity.CENTER;setPadding(6,9,6,9);background=bg;layoutParams=LinearLayout.LayoutParams((widths[index]*resources.displayMetrics.density).toInt(),-2)})
            }
            table.addView(line)
        }
        row(listOf("Date","Narration","Debit (₹)","Credit (₹)","Balance (₹)"),true)
        var running=0.0
        val dateFmt=SimpleDateFormat("dd.MM.yyyy",Locale.getDefault())
        row(listOf("","Opening Balance","—","—",money(running)))
        entries.sortedBy{it.first}.forEach{e->
            if(e.third)running+=e.second.second else running-=e.second.second
            row(listOf(dateFmt.format(Date(e.first)),e.second.first,if(e.third)money(e.second.second) else "—",if(e.third)"—" else money(e.second.second),money(kotlin.math.abs(running))+(if(running>0.009)" Dr" else if(running < -0.009)" Cr" else "")))
        }
        horizontal.addView(table);body.addView(horizontal)
        val debit=entries.filter{it.third}.sumOf{it.second.second}
        val credit=entries.filter{!it.third}.sumOf{it.second.second}
        val totals=card()
        totals.addView(label(debitTitle+": "+money(debit),14f))
        totals.addView(label(creditTitle+": "+money(credit),14f))
        totals.addView(label("Closing balance: "+money(kotlin.math.abs(running))+(if(running>0.009)" Dr" else if(running < -0.009)" Cr" else ""),16f))
    }

    private fun oilSupplierEditEntry(v:OilSupplier,bill:Boolean,oldDate:Long,oldAmount:Double,oldNo:String,oldNote:String,oldType:String,oldRebate:Double=0.0,onSave:(Long,Double,String,String,String,Double)->Unit) {
        val panel=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(20,8,20,4)}
        val category=Spinner(this)
        category.adapter=ArrayAdapter(this,android.R.layout.simple_spinner_dropdown_item,if(bill) listOf("Bill purchase","Cash purchase") else listOf("Bill payment","Cash payment"))
        category.setSelection(if(oldType=="Cash")1 else 0)
        val fmt=SimpleDateFormat("dd-MM-yyyy",Locale.getDefault())
        var selected=Calendar.getInstance().apply{timeInMillis=oldDate}
        val dateText=label("Date: "+fmt.format(selected.time),15f)
        panel.addView(Button(this).apply{text="Select date";setOnClickListener{DatePickerDialog(this@MainActivity,{_,y,mo,day->selected=Calendar.getInstance().apply{set(y,mo,day,0,0,0);set(Calendar.MILLISECOND,0)};dateText.text="Date: "+fmt.format(selected.time)},selected.get(Calendar.YEAR),selected.get(Calendar.MONTH),selected.get(Calendar.DAY_OF_MONTH)).show()}})
        panel.addView(dateText);panel.addView(category)
        val amount=field(if(bill)"Purchase amount before GST (₹)" else "Amount (₹)",oldAmount.toString(),InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
        val gst=field("GST percentage (%)","0",InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
        val gstPreview=label("",14f)
        val number=field("Bill / invoice number",oldNo);val note=field("Note",oldNote)
        val rebate=field("Rebate amount (₹)",if(oldRebate>0.0)oldRebate.toString() else "0",InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
        panel.addView(amount)
        if(!bill)panel.addView(rebate)
        if(bill){panel.addView(gst);panel.addView(gstPreview);panel.addView(number)}
        panel.addView(note)
        fun refreshPurchaseGst(){
            val showGst=bill && category.selectedItemPosition==0
            gst.visibility=if(showGst)View.VISIBLE else View.GONE
            gstPreview.visibility=if(showGst)View.VISIBLE else View.GONE
            val base=amount.text.toString().toDoubleOrNull()?:0.0
            val rate=gst.text.toString().toDoubleOrNull()?:0.0
            gstPreview.text="GST amount: "+money(base*rate/100.0)+"\\nFinal purchase amount (including GST): "+money(base+base*rate/100.0)
        }
        category.onItemSelectedListener=object:android.widget.AdapterView.OnItemSelectedListener{
            override fun onNothingSelected(parent:android.widget.AdapterView<*>?){}
            override fun onItemSelected(parent:android.widget.AdapterView<*>?,view:View?,position:Int,id:Long){refreshPurchaseGst()}
        }
        val gstWatcher=object:TextWatcher{
            override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int){}
            override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int){refreshPurchaseGst()}
            override fun afterTextChanged(s:Editable?){}
        }
        amount.addTextChangedListener(gstWatcher);gst.addTextChangedListener(gstWatcher)
        val dlg=AlertDialog.Builder(this).setTitle(if(bill)"Edit purchase" else "Edit payment").setView(panel).setNegativeButton("Cancel",null).setPositiveButton("Save",null).create()
        dlg.setOnShowListener{refreshPurchaseGst();dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener{
            val base=amount.text.toString().toDoubleOrNull()
            if(base==null||base<=0){amount.error="Enter valid amount";return@setOnClickListener}
            val type=if(category.selectedItemPosition==0)"Bill" else "Cash"
            val rate=if(bill && type=="Bill")gst.text.toString().toDoubleOrNull()?:0.0 else 0.0
            if(rate<0||rate>100){gst.error="Enter GST between 0 and 100";return@setOnClickListener}
            val finalAmount=if(bill && type=="Bill")base+(base*rate/100.0) else base
            val rebateValue=if(!bill)rebate.text.toString().toDoubleOrNull()?:0.0 else 0.0
            if(rebateValue<0){rebate.error="Enter a valid rebate amount";return@setOnClickListener}
            onSave(selected.timeInMillis,finalAmount,number.text.toString().trim(),note.text.toString().trim(),type,rebateValue)
            dlg.dismiss()
        }}
        dlg.show()
    }

    private fun oilSupplierLedger(v:OilSupplier) {
        baseScreen(v.name+" • Purchase ledger",{oilSupplierScreen()})
        lifecycleScope.launch {
            val bills=withContext(Dispatchers.IO){dao.oilPurchases(v.id)}
            val payments=withContext(Dispatchers.IO){dao.oilSupplierPayments(v.id)}
            val sameParty=withContext(Dispatchers.IO){dao.allOilCustomers().firstOrNull{it.name.trim().equals(v.name.trim(),true)}}
            val salesToParty=if(sameParty==null) emptyList() else withContext(Dispatchers.IO){dao.oilSales(sameParty.id)}
            val returnsFromParty=if(sameParty==null) emptyList() else withContext(Dispatchers.IO){dao.oilReturns(sameParty.id)}
            val collectionsFromParty=if(sameParty==null) emptyList() else withContext(Dispatchers.IO){dao.oilCollections(sameParty.id)}
            val billPurchase=bills.filter{it.purchaseType=="Bill"}.sumOf{it.amount}
            val cashPurchase=bills.filter{it.purchaseType=="Cash"}.sumOf{it.amount}
            val billPaid=payments.filter{it.paymentType=="Bill"}.sumOf{it.amount}
            val cashPaid=payments.filter{it.paymentType=="Cash"}.sumOf{it.amount}
            val billSales=salesToParty.filter{it.saleType=="Bill"}.sumOf{it.amount}
            val cashSales=salesToParty.filter{it.saleType=="Cash"}.sumOf{it.amount}
            val billReturns=returnsFromParty.filter{it.returnType=="Bill"}.sumOf{it.amount}
            val cashReturns=returnsFromParty.filter{it.returnType=="Cash"}.sumOf{it.amount}
            val billCollections=collectionsFromParty.filter{it.collectionType=="Bill"}.sumOf{it.amount}
            val cashCollections=collectionsFromParty.filter{it.collectionType=="Cash"}.sumOf{it.amount}
            val billRebate=payments.filter{it.paymentType=="Bill"}.sumOf{it.rebateAmount}
            val billNet=billPurchase-billPaid+billRebate-billSales+billReturns+billCollections
            val cashNet=cashPurchase-cashPaid-cashSales+cashReturns+cashCollections
            val net=billNet+cashNet
            statCard("NET BALANCE WITH PARTY",money(kotlin.math.abs(net)),if(net>=0)"Net payable to party" else "Net receivable from party")
            val split=card()
            split.addView(label("BILL LEDGER\nPurchase: "+money(billPurchase)+" • Sale: "+money(billSales)+" • Return: "+money(billReturns)+"\nPayment to supplier: "+money(billPaid)+" • Rebate: "+money(billRebate)+" • Collection from party: "+money(billCollections)+"\nNET BILL BALANCE: "+money(kotlin.math.abs(billNet))+" ("+(if(billNet>=0)"Payable" else "Receivable")+")\n\nCASH / WITHOUT BILL LEDGER\nPurchase: "+money(cashPurchase)+" • Sale: "+money(cashSales)+" • Return: "+money(cashReturns)+"\nPayment to supplier: "+money(cashPaid)+" • Collection from party: "+money(cashCollections)+"\nNET CASH BALANCE: "+money(kotlin.math.abs(cashNet))+" ("+(if(cashNet>=0)"Payable" else "Receivable")+")",14f))
            oilLedgerSummary(bills.map{Triple(it.purchaseDate,Pair(it.purchaseType+" purchase • "+it.billNumber.ifBlank{it.purchaseType},it.amount),true)}+payments.flatMap{p->listOfNotNull(Triple(p.paymentDate,Pair(p.paymentType+" payment made",p.amount),false),if(p.rebateAmount>0.0)Triple(p.paymentDate,Pair("Rebate received with payment",p.rebateAmount),true) else null)}+salesToParty.map{Triple(it.saleDate,Pair("Sold items to party • "+it.saleType,it.amount),false)}+returnsFromParty.map{Triple(it.returnDate,Pair(it.returnType+" customer return",it.amount),true)}+collectionsFromParty.map{Triple(it.collectionDate,Pair(it.collectionType+" collection received",it.amount),true)},"Debit (Purchases + Returns + Collections)","Credit (Supplier payments + Sales)")
            fun showPurchaseRecords(records:List<OilPurchase>,heading:String) {
                body.addView(label(heading,17f))
                if(records.isEmpty()) body.addView(label("No entries recorded.",13f))
                records.forEach{b->
                    val c=card()
                    val row=LinearLayout(this@MainActivity).apply{orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL}
                    val details=LinearLayout(this@MainActivity).apply{orientation=LinearLayout.VERTICAL}
                    details.addView(label(SimpleDateFormat("dd MMM yyyy",Locale.getDefault()).format(Date(b.purchaseDate)),12f))
                    details.addView(label(if(b.purchaseType=="Cash")"CASH / WITHOUT BILL PURCHASE" else "BILL PURCHASE",15f))
                    if(b.billNumber.isNotBlank()) details.addView(label("Invoice: "+b.billNumber,13f))
                    if(b.note.isNotBlank()) details.addView(label("Note: "+b.note,13f))
                    details.addView(label("Amount: "+money(b.amount),14f))
                    row.addView(details,LinearLayout.LayoutParams(0,-2,1f))
                    val edit=Button(this@MainActivity).apply{text="Edit";textSize=11f;minWidth=0;minimumWidth=0;setPadding(8,4,8,4);setOnClickListener{oilSupplierEditEntry(v,true,b.purchaseDate,b.amount,b.billNumber,b.note,b.purchaseType){date,amount,no,note,type,_->lifecycleScope.launch{withContext(Dispatchers.IO){dao.updateOilPurchase(b.copy(purchaseDate=date,amount=amount,billNumber=no,note=note,purchaseType=type))};oilSupplierLedger(v)}}}}
                    val delete=Button(this@MainActivity).apply{text="Delete";textSize=11f;minWidth=0;minimumWidth=0;setPadding(8,4,8,4);setTextColor(Color.RED);setOnClickListener{AlertDialog.Builder(this@MainActivity).setMessage("Delete this purchase entry?").setNegativeButton("No",null).setPositiveButton("Yes"){_,_->lifecycleScope.launch{withContext(Dispatchers.IO){dao.deleteOilPurchase(b.id)};oilSupplierLedger(v)}}.show()}}
                    row.addView(edit,LinearLayout.LayoutParams(-2,-2).apply{leftMargin=4})
                    row.addView(delete,LinearLayout.LayoutParams(-2,-2).apply{leftMargin=4})
                    c.addView(row);body.addView(c)
                }
            }
            showPurchaseRecords(bills.filter{it.purchaseType=="Bill"},"PURCHASES WITH BILL")
            showPurchaseRecords(bills.filter{it.purchaseType=="Cash"},"CASH / WITHOUT BILL PURCHASES")
            body.addView(label("PAYMENT RECORDS",17f))
            payments.forEach{p->
                val c=card()
                val row=LinearLayout(this@MainActivity).apply{orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL}
                val details=LinearLayout(this@MainActivity).apply{orientation=LinearLayout.VERTICAL}
                details.addView(label(SimpleDateFormat("dd MMM yyyy",Locale.getDefault()).format(Date(p.paymentDate)),12f))
                details.addView(label(p.paymentType+" payment made: "+money(p.amount)+(if(p.rebateAmount>0.0)" • Rebate: "+money(p.rebateAmount) else ""),14f))
                row.addView(details,LinearLayout.LayoutParams(0,-2,1f))
                val edit=Button(this@MainActivity).apply{text="Edit";textSize=11f;minWidth=0;minimumWidth=0;setPadding(8,4,8,4);setOnClickListener{oilSupplierEditEntry(v,false,p.paymentDate,p.amount,"",p.note,p.paymentType,p.rebateAmount){date,amount,_,note,type,rebate->lifecycleScope.launch{withContext(Dispatchers.IO){dao.updateOilSupplierPayment(p.copy(paymentDate=date,amount=amount,note=note,paymentType=type,rebateAmount=rebate))};oilSupplierLedger(v)}}}}
                val delete=Button(this@MainActivity).apply{text="Delete";textSize=11f;minWidth=0;minimumWidth=0;setPadding(8,4,8,4);setTextColor(Color.RED);setOnClickListener{AlertDialog.Builder(this@MainActivity).setMessage("Delete this payment?").setNegativeButton("No",null).setPositiveButton("Yes"){_,_->lifecycleScope.launch{withContext(Dispatchers.IO){dao.deleteOilSupplierPayment(p.id)};oilSupplierLedger(v)}}.show()}}
                row.addView(edit,LinearLayout.LayoutParams(-2,-2).apply{leftMargin=4})
                row.addView(delete,LinearLayout.LayoutParams(-2,-2).apply{leftMargin=4})
                c.addView(row)
            }
        }
    }

    private fun oilCustomerLedger(v:OilCustomer) {
        baseScreen(v.name+" • Sales ledger",{oilCustomerScreen()})
        lifecycleScope.launch {
            try {
            val bills=withContext(Dispatchers.IO){dao.oilSales(v.id)}
            val collections=withContext(Dispatchers.IO){dao.oilCollections(v.id)}
            val returns=withContext(Dispatchers.IO){dao.oilReturns(v.id)}
            // A party registered as both supplier and customer has one combined ledger here.
            val sameSupplier=withContext(Dispatchers.IO){dao.allOilSuppliers().firstOrNull{it.name.trim().equals(v.name.trim(),true)}}
            val partyPurchases=if(sameSupplier==null) emptyList() else withContext(Dispatchers.IO){dao.oilPurchases(sameSupplier.id)}
            val supplierPayments=if(sameSupplier==null) emptyList() else withContext(Dispatchers.IO){dao.oilSupplierPayments(sameSupplier.id)}
            val total=bills.sumOf{it.amount};val received=collections.sumOf{it.amount};val returned=returns.sumOf{it.amount}
            val billSales=bills.filter{it.saleType=="Bill"}.sumOf{it.amount}
            val cashSales=bills.filter{it.saleType=="Cash"}.sumOf{it.amount}
            val billReturns=returns.filter{it.returnType=="Bill"}.sumOf{it.amount}
            val cashReturns=returns.filter{it.returnType=="Cash"}.sumOf{it.amount}
            val billCollections=collections.filter{it.collectionType=="Bill"}.sumOf{it.amount}
            val cashCollections=collections.filter{it.collectionType=="Cash"}.sumOf{it.amount}
            val billPurchases=partyPurchases.filter{it.purchaseType=="Bill"}.sumOf{it.amount}
            val cashPurchases=partyPurchases.filter{it.purchaseType=="Cash"}.sumOf{it.amount}
            val billSupplierPayments=supplierPayments.filter{it.paymentType=="Bill"}.sumOf{it.amount}
            val billSupplierRebate=supplierPayments.sumOf{it.rebateAmount}
            val cashSupplierPayments=supplierPayments.filter{it.paymentType=="Cash"}.sumOf{it.amount}
            val billNet=billSales+billSupplierPayments+billSupplierRebate-billPurchases-billReturns-billCollections
            val cashNet=cashSales+cashSupplierPayments-cashPurchases-cashReturns-cashCollections
            val combinedNet=billNet+cashNet
            statCard(if(sameSupplier==null)"BALANCE TO COLLECT" else if(combinedNet>=0)"NET RECEIVABLE" else "NET PAYABLE",money(kotlin.math.abs(if(sameSupplier==null)total-returned-received else combinedNet)),"Sales "+money(total)+" • Purchases "+money(partyPurchases.sumOf{it.amount})+" • Returns "+money(returned)+" • Customer collections "+money(received))
            fun showSaleCategory(title:String,type:String) {
                val categorySales=bills.filter{it.saleType==type}
                val categoryReturns=returns.filter{it.returnType==type}
                val categoryCollections=collections.filter{it.collectionType==type}
                body.addView(label(title+" • TOTAL: "+money(categorySales.sumOf{it.amount}),17f))
                val purchaseEntries=partyPurchases.filter{it.purchaseType==type}.map{Triple(it.purchaseDate,Pair("Purchase from party • "+it.billNumber.ifBlank{if(type=="Bill")"Bill purchase" else "Cash purchase"},it.amount),false)}
                val paymentEntries=supplierPayments.filter{it.paymentType==type}.map{p->Triple(p.paymentDate,Pair("Payment made to party",p.amount),true)}+(if(type=="Bill")supplierPayments.filter{it.rebateAmount>0.0}.map{p->Triple(p.paymentDate,Pair("Rebate received with payment",p.rebateAmount),true)} else emptyList())
                oilLedgerSummary(categorySales.map{Triple(it.saleDate,Pair("Sale • "+it.billNumber.ifBlank{if(type=="Bill")"Bill" else "Cash / without bill"},it.amount),true)}+categoryReturns.map{Triple(it.returnDate,Pair("Customer return",it.amount),false)}+categoryCollections.map{Triple(it.collectionDate,Pair("Collection received from party",it.amount),false)}+purchaseEntries+paymentEntries,"Debit (Sales + Supplier payments)","Credit (Purchases + Returns + Collections)")
                categorySales.sortedByDescending{it.saleDate}.forEach{b->
                    val c=card();c.addView(label(SimpleDateFormat("dd MMM yyyy",Locale.getDefault()).format(Date(b.saleDate)),12f))
                    c.addView(label(if(type=="Bill")"Bill sale • "+b.billNumber.ifBlank{"Bill"} else "Cash sale (without bill)",15f));c.addView(label("Amount: "+money(b.amount),14f))
                    val row=LinearLayout(this@MainActivity).apply{orientation=LinearLayout.HORIZONTAL}
                    row.addView(Button(this@MainActivity).apply{text="Edit";textSize=12f;minWidth=0;minimumWidth=0;setPadding(8,4,8,4);setOnClickListener{oilSaleEditEntry(v,b)}},LinearLayout.LayoutParams(0,-2,1f).apply{rightMargin=4})
                    row.addView(Button(this@MainActivity).apply{text="Delete";textSize=12f;minWidth=0;minimumWidth=0;setPadding(8,4,8,4);setTextColor(Color.RED);setOnClickListener{AlertDialog.Builder(this@MainActivity).setMessage("Delete this sales entry?").setNegativeButton("No",null).setPositiveButton("Yes"){_,_->lifecycleScope.launch{withContext(Dispatchers.IO){dao.deleteOilSale(b.id)};oilCustomerLedger(v)}}.show()}},LinearLayout.LayoutParams(0,-2,1f).apply{leftMargin=4})
                    c.addView(row,LinearLayout.LayoutParams(-1,-2))
                }
                categoryReturns.sortedByDescending{it.returnDate}.forEach{r->
                    val c=card();c.addView(label(SimpleDateFormat("dd MMM yyyy",Locale.getDefault()).format(Date(r.returnDate)),12f))
                    c.addView(label("Customer return • "+r.billNumber.ifBlank{type+" return"},15f));c.addView(label("Return amount: "+money(r.amount),14f))
                    val row=LinearLayout(this@MainActivity).apply{orientation=LinearLayout.HORIZONTAL}
                    row.addView(Button(this@MainActivity).apply{text="Edit";textSize=12f;minWidth=0;minimumWidth=0;setPadding(8,4,8,4);setOnClickListener{oilReturnEntry(v,r)}},LinearLayout.LayoutParams(0,-2,1f).apply{rightMargin=4})
                    row.addView(Button(this@MainActivity).apply{text="Delete";textSize=12f;minWidth=0;minimumWidth=0;setPadding(8,4,8,4);setTextColor(Color.RED);setOnClickListener{AlertDialog.Builder(this@MainActivity).setMessage("Delete this customer return?").setNegativeButton("No",null).setPositiveButton("Yes"){_,_->lifecycleScope.launch{withContext(Dispatchers.IO){dao.deleteOilReturn(r.id)};oilCustomerLedger(v)}}.show()}},LinearLayout.LayoutParams(0,-2,1f).apply{leftMargin=4})
                    c.addView(row)
                }
                categoryCollections.sortedByDescending{it.collectionDate}.forEach{p->
                    val c=card();c.addView(label(SimpleDateFormat("dd MMM yyyy",Locale.getDefault()).format(Date(p.collectionDate)),12f));c.addView(label("Collection • "+money(p.amount),14f))
                    val row=LinearLayout(this@MainActivity).apply{orientation=LinearLayout.HORIZONTAL}
                    row.addView(Button(this@MainActivity).apply{text="Edit";textSize=12f;minWidth=0;minimumWidth=0;setPadding(8,4,8,4);setOnClickListener{hosieryEntryDialog(v.name,false,"","Edit collection",p.collectionDate,p.amount,"",p.note){date,amount,_,note->lifecycleScope.launch{withContext(Dispatchers.IO){dao.updateOilCollection(p.copy(collectionDate=date,amount=amount,note=note,collectionType=type))};oilCustomerLedger(v)}}}},LinearLayout.LayoutParams(0,-2,1f).apply{rightMargin=4})
                    row.addView(Button(this@MainActivity).apply{text="Delete";textSize=12f;minWidth=0;minimumWidth=0;setPadding(8,4,8,4);setTextColor(Color.RED);setOnClickListener{AlertDialog.Builder(this@MainActivity).setMessage("Delete this collection?").setNegativeButton("No",null).setPositiveButton("Yes"){_,_->lifecycleScope.launch{withContext(Dispatchers.IO){dao.deleteOilCollection(p.id)};oilCustomerLedger(v)}}.show()}},LinearLayout.LayoutParams(0,-2,1f).apply{leftMargin=4})
                    c.addView(row)
                }
                // Keep shared-party purchases inside their matching category ledger.
                if(sameSupplier!=null){
                    partyPurchases.filter{it.purchaseType==type}.sortedByDescending{it.purchaseDate}.forEach{purchase->
                        val c=card()
                        val row=LinearLayout(this@MainActivity).apply{orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL}
                        val details=LinearLayout(this@MainActivity).apply{orientation=LinearLayout.VERTICAL}
                        details.addView(label(SimpleDateFormat("dd MMM yyyy",Locale.getDefault()).format(Date(purchase.purchaseDate)),12f))
                        details.addView(label(if(type=="Cash")"CASH / WITHOUT BILL PURCHASE" else "BILL PURCHASE",14f))
                        if(purchase.billNumber.isNotBlank()) details.addView(label("Invoice: "+purchase.billNumber,12f))
                        if(purchase.note.isNotBlank()) details.addView(label("Note: "+purchase.note,12f))
                        details.addView(label("Purchase amount: "+money(purchase.amount),14f))
                        row.addView(details,LinearLayout.LayoutParams(0,-2,1f))
                        val edit=Button(this@MainActivity).apply{text="Edit";textSize=11f;minWidth=0;minimumWidth=0;setPadding(6,4,6,4);setOnClickListener{oilSupplierEditEntry(sameSupplier,true,purchase.purchaseDate,purchase.amount,purchase.billNumber,purchase.note,purchase.purchaseType){date,amount,no,note,newType,_->lifecycleScope.launch{withContext(Dispatchers.IO){dao.updateOilPurchase(purchase.copy(purchaseDate=date,amount=amount,billNumber=no,note=note,purchaseType=newType))};toast("Purchase updated");oilCustomerLedger(v)}}}}
                        val delete=Button(this@MainActivity).apply{text="Delete";textSize=11f;minWidth=0;minimumWidth=0;setPadding(6,4,6,4);setTextColor(Color.RED);setOnClickListener{AlertDialog.Builder(this@MainActivity).setMessage("Delete this purchase entry?").setNegativeButton("No",null).setPositiveButton("Yes"){_,_->lifecycleScope.launch{withContext(Dispatchers.IO){dao.deleteOilPurchase(purchase.id)};toast("Purchase deleted");oilCustomerLedger(v)}}.show()}}
                        row.addView(edit,LinearLayout.LayoutParams(-2,-2).apply{leftMargin=2})
                        row.addView(delete,LinearLayout.LayoutParams(-2,-2).apply{leftMargin=2})
                        c.addView(row)
                    }
                }
            }
            showSaleCategory("BILL LEDGER","Bill")
            showSaleCategory("CASH / WITHOUT BILL LEDGER","Cash")
            } catch (e: Exception) {
                toast("Unable to open shared party ledger: "+(e.message ?: e.javaClass.simpleName))
            }
        }
    }

    private fun hosieryFactoryLedger(f:HosieryFactory) {
        baseScreen(f.name+" • Factory ledger", { hosieryFactoryScreen() })
        lifecycleScope.launch {
            val bills=withContext(Dispatchers.IO){dao.hosieryFactoryBills(f.id)}
            val payments=withContext(Dispatchers.IO){dao.hosieryFactoryPayments(f.id)}
            val total=bills.sumOf{it.amount};val paid=payments.sumOf{it.amount}
            statCard("BALANCE PAYABLE",money(total-paid),"Bills ${money(total)} • Paid ${money(paid)}")
            button("+ Add cloth bill",{hosieryFactoryEntry(f,true)},false);button("+ Record payment",{hosieryFactoryEntry(f,false)},false)
            bills.sortedByDescending{it.billDate}.forEach { bill ->
                val c=card()
                c.addView(label(SimpleDateFormat("dd MMM yyyy",Locale.getDefault()).format(Date(bill.billDate)),12f))
                c.addView(label("Cloth bill • "+bill.billNumber.ifBlank{"Bill"},15f))
                c.addView(label("Bill: ${money(bill.amount)}",14f))
                c.addView(label(bill.note,12f))
                c.addView(Button(this@MainActivity).apply{text="Edit bill details";setOnClickListener{
                    hosieryEntryDialog(f.name,true,"Edit cloth purchase bill","",bill.billDate,bill.amount,bill.billNumber,bill.note) { date,amount,no,note ->
                        lifecycleScope.launch { withContext(Dispatchers.IO) { dao.updateHosieryFactoryBill(bill.copy(billDate=date,amount=amount,billNumber=no,note=note)) }; toast("Factory bill updated"); hosieryFactoryLedger(f) }
                    }
                }})
            }
            payments.sortedByDescending{it.paymentDate}.forEach { payment ->
                val c=card()
                c.addView(label(SimpleDateFormat("dd MMM yyyy",Locale.getDefault()).format(Date(payment.paymentDate)),12f))
                c.addView(label("Payment made",15f));c.addView(label("Paid: ${money(payment.amount)}",14f))
            }
        }
    }

    private fun hosieryBuyerLedger(b:HosieryBuyer) {
        baseScreen(b.name+" • Sales ledger", { hosieryBuyerScreen() })
        lifecycleScope.launch {
            try {
                val bills=withContext(Dispatchers.IO){dao.hosierySales(b.id)}
                val collections=withContext(Dispatchers.IO){dao.hosieryCollections(b.id)}
                val total=bills.sumOf{it.amount}
                val receivedTotal=collections.sumOf{it.amount}
                val discountTotal=collections.sumOf{it.discount}
                val got=receivedTotal+discountTotal
                val closing=total-got
                val dateFormat=SimpleDateFormat("dd.MM.yyyy",Locale.getDefault())
                val sortedEntries = (bills.map { Triple(it.billDate, Pair("Sales bill • "+it.billNumber.ifBlank{"Bill"}, it.amount), true) } +
                    collections.flatMap { collection ->
                        buildList {
                            if(collection.amount>0.0) add(Triple(collection.collectionDate,Pair("Record collection",collection.amount),false))
                            if(collection.discount>0.0) add(Triple(collection.collectionDate,Pair("Discount",collection.discount),false))
                        }
                    }).sortedWith(compareBy<Triple<Long, Pair<String, Double>, Boolean>> { it.first }.thenBy { if(it.third) 0 else 1 }.thenBy { it.second.first })

                // Summary table is an additional section; the existing individual records remain below it.
                statCard("BALANCE TO COLLECT",money(closing),"Sales ${money(total)} • Collected ${money(got)}")
                body.addView(label("ACCOUNT LEDGER SUMMARY",17f))
                body.addView(label("Debit = sales bills  •  Credit = received payments + discounts",12f))
                val horizontal = HorizontalScrollView(this@MainActivity).apply { isHorizontalScrollBarEnabled=true }
                val table = LinearLayout(this@MainActivity).apply { orientation=LinearLayout.VERTICAL; setBackgroundColor(Color.WHITE) }
                val widths = listOf(104,230,125,125,135)
                fun cellRow(values:List<String>, header:Boolean=false) {
                    val row=LinearLayout(this@MainActivity).apply { orientation=LinearLayout.HORIZONTAL }
                    values.forEachIndexed { index,value ->
                        val border=GradientDrawable().apply {
                            setColor(if(header) Color.rgb(232,238,234) else Color.WHITE)
                            setStroke(1,Color.rgb(90,90,90))
                        }
                        row.addView(TextView(this@MainActivity).apply {
                            text=value; textSize=if(header) 12f else 11.5f
                            setTextColor(Color.BLACK)
                            if(header) setTypeface(null,Typeface.BOLD)
                            gravity=if(index==1) Gravity.CENTER_VERTICAL or Gravity.START else Gravity.CENTER
                            setPadding(6,9,6,9); background=border
                            layoutParams=LinearLayout.LayoutParams((widths[index]*resources.displayMetrics.density).toInt(),LinearLayout.LayoutParams.WRAP_CONTENT)
                        })
                    }
                    table.addView(row)
                }
                cellRow(listOf("Date","Narration","Debit (₹)","Credit (₹)","Balance (₹)"),true)
                var running=0.0
                cellRow(listOf(dateFormat.format(Date(sortedEntries.firstOrNull()?.first ?: System.currentTimeMillis())),"Opening Balance","—","—",money(running)))
                sortedEntries.forEach { entry ->
                    if(entry.third) running+=entry.second.second else running-=entry.second.second
                    cellRow(listOf(dateFormat.format(Date(entry.first)),entry.second.first,
                        if(entry.third) money(entry.second.second) else "—",
                        if(entry.third) "—" else money(entry.second.second),
                        money(running)+(if(running>0.009) " Dr" else if(running < -0.009) " Cr" else "")))
                }
                horizontal.addView(table)
                body.addView(horizontal)
                val totals=card()
                totals.addView(label("Debit total (Sales): ${money(total)}",14f))
                totals.addView(label("Credit total (Received + Discount): ${money(got)}",14f))
                totals.addView(label("Actual amount received: ${money(receivedTotal)}  •  Discount: ${money(discountTotal)}",12f))
                totals.addView(label("Opening balance: ₹0.00",13f))
                totals.addView(label("Closing balance: ${money(closing)}",16f))

                // PDF download/share action directly below the summary table.
                button("⬇  Download ledger summary PDF", {
                    createHosieryBuyerLedgerPdf(b, sortedEntries, total, got, closing)
                }, false)

                // Keep the previous entry actions and one-by-one record cards.
                button("+ Add sales bill",{hosieryBuyerEntry(b,true)},false)
                button("+ Record collection",{hosieryBuyerEntry(b,false)},false)
                body.addView(label("INDIVIDUAL SALES BILL RECORDS",17f))
                if(bills.isEmpty()) body.addView(label("No sales bills recorded yet."))
                bills.sortedWith(compareByDescending<HosierySale>{it.billDate}.thenByDescending{it.id}).forEach { bill ->
                    val c=card()
                    val row=LinearLayout(this@MainActivity).apply { orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER_VERTICAL }
                    val details=LinearLayout(this@MainActivity).apply { orientation=LinearLayout.VERTICAL }
                    details.addView(label(dateFormat.format(Date(bill.billDate)),12f))
                    details.addView(label("Sales bill • "+bill.billNumber.ifBlank{"Bill"},15f))
                    details.addView(label("Bill amount: ${money(bill.amount)}",14f))
                    row.addView(details,LinearLayout.LayoutParams(0,-2,1f))
                    val edit=Button(this@MainActivity).apply {
                        text="Edit"; textSize=11f; minWidth=0; minimumWidth=0; setPadding(8,4,8,4)
                        setOnClickListener {
                            hosieryEntryDialog(b.name,true,"Edit sales bill","",bill.billDate,bill.amount,bill.billNumber,bill.note) { date,amount,no,note ->
                                lifecycleScope.launch {
                                    withContext(Dispatchers.IO) { dao.updateHosierySale(bill.copy(billDate=date,amount=amount,billNumber=no,note=note)) }
                                    toast("Sales bill updated")
                                    hosieryBuyerLedger(b)
                                }
                            }
                        }
                    }
                    val delete=Button(this@MainActivity).apply {
                        text="Delete"; textSize=11f; minWidth=0; minimumWidth=0; setPadding(8,4,8,4); setTextColor(Color.RED)
                        setOnClickListener {
                            AlertDialog.Builder(this@MainActivity).setTitle("Delete sales bill?")
                                .setMessage("Delete this sales bill of ${money(bill.amount)}?")
                                .setNegativeButton("No",null).setPositiveButton("Yes") { _,_ ->
                                    lifecycleScope.launch {
                                        withContext(Dispatchers.IO) { dao.deleteHosierySale(bill.id) }
                                        toast("Sales bill deleted")
                                        hosieryBuyerLedger(b)
                                    }
                                }.show()
                        }
                    }
                    row.addView(edit,LinearLayout.LayoutParams(-2,-2).apply { leftMargin=4 })
                    row.addView(delete,LinearLayout.LayoutParams(-2,-2).apply { leftMargin=4 })
                    c.addView(row)
                    if(bill.note.isNotBlank()) c.addView(label("Note: "+bill.note,12f))
                }
                body.addView(label("INDIVIDUAL COLLECTION RECORDS",17f))
                if(collections.isEmpty()) body.addView(label("No collections recorded yet."))
                collections.sortedWith(compareByDescending<HosieryCollection>{it.collectionDate}.thenByDescending{it.id}).forEach { collection ->
                    val c=card()
                    val row=LinearLayout(this@MainActivity).apply { orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER_VERTICAL }
                    val details=LinearLayout(this@MainActivity).apply { orientation=LinearLayout.VERTICAL }
                    details.addView(label(dateFormat.format(Date(collection.collectionDate)),12f))
                    details.addView(label("Record collection",15f))
                    details.addView(label("Amount received: ${money(collection.amount)}",14f))
                    if(collection.discount>0.0) details.addView(label("Discount: ${money(collection.discount)}",13f))
                    details.addView(label("Total credit: ${money(collection.amount+collection.discount)}",13f))
                    row.addView(details,LinearLayout.LayoutParams(0,-2,1f))
                    val edit=Button(this@MainActivity).apply {
                        text="Edit"; textSize=11f; minWidth=0; minimumWidth=0; setPadding(8,4,8,4)
                        setOnClickListener {
                            hosieryCollectionDialog(b.name,collection.collectionDate,collection.amount,collection.discount,collection.note) { date,amount,discount,note ->
                                lifecycleScope.launch {
                                    withContext(Dispatchers.IO) { dao.updateHosieryCollection(collection.copy(collectionDate=date,amount=amount,discount=discount,note=note)) }
                                    toast("Collection updated")
                                    hosieryBuyerLedger(b)
                                }
                            }
                        }
                    }
                    val delete=Button(this@MainActivity).apply {
                        text="Delete"; textSize=11f; minWidth=0; minimumWidth=0; setPadding(8,4,8,4); setTextColor(Color.RED)
                        setOnClickListener {
                            AlertDialog.Builder(this@MainActivity).setTitle("Delete collection?")
                                .setMessage("Delete this collection of ${money(collection.amount)}?")
                                .setNegativeButton("No",null).setPositiveButton("Yes") { _,_ ->
                                    lifecycleScope.launch {
                                        withContext(Dispatchers.IO) { dao.deleteHosieryCollection(collection.id) }
                                        toast("Collection deleted")
                                        hosieryBuyerLedger(b)
                                    }
                                }.show()
                        }
                    }
                    row.addView(edit,LinearLayout.LayoutParams(-2,-2).apply { leftMargin=4 })
                    row.addView(delete,LinearLayout.LayoutParams(-2,-2).apply { leftMargin=4 })
                    c.addView(row)
                    if(collection.note.isNotBlank()) c.addView(label("Note: "+collection.note,12f))
                }
            } catch (e: Exception) {
                android.util.Log.e("HosieryLedger", "Unable to open wholesaler ledger", e)
                toast("Unable to open ledger: ${e.message ?: "Unknown error"}")
            }
        }
    }

    private fun createHosieryBuyerLedgerPdf(
        buyer:HosieryBuyer,
        entries:List<Triple<Long, Pair<String, Double>, Boolean>>,
        totalDebit:Double,
        totalCredit:Double,
        closingBalance:Double
    ) {
        try {
            val pdf=PdfDocument()
            val pageWidth=842
            val pageHeight=595
            val margin=28f
            val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply { color=Color.BLACK; textSize=10f }
            val bold=Paint(Paint.ANTI_ALIAS_FLAG).apply { color=Color.BLACK; textSize=10f; typeface=Typeface.create(Typeface.DEFAULT,Typeface.BOLD) }
            val linePaint=Paint(Paint.ANTI_ALIAS_FLAG).apply { color=Color.BLACK; strokeWidth=0.8f; style=Paint.Style.STROKE }
            val dateFormat=SimpleDateFormat("dd.MM.yyyy",Locale.getDefault())
            val widths=floatArrayOf(82f,330f,112f,112f,150f)
            var pageNumber=0
            var page:PdfDocument.Page?=null
            var canvas:Canvas?=null
            var y=0f
            fun startPage() {
                pageNumber++
                page=pdf.startPage(PdfDocument.PageInfo.Builder(pageWidth,pageHeight,pageNumber).create())
                canvas=page!!.canvas
                val c=canvas!!
                c.drawText("GULATI ENTERPRISE",pageWidth/2f,34f,Paint(bold).apply{textSize=17f;textAlign=Paint.Align.CENTER})
                c.drawText(buyer.name,margin,62f,Paint(bold).apply{textSize=13f})
                c.drawText("HOSIERY WHOLESALER LEDGER",margin,79f,paint)
                c.drawText("Page $pageNumber",pageWidth-margin,62f,Paint(paint).apply{textAlign=Paint.Align.RIGHT})
                y=101f
                val headers=listOf("Date","Narration","Debit","Credit","Balance")
                var x=margin
                headers.forEachIndexed { i,h ->
                    c.drawRect(x,y,x+widths[i],y+25f,linePaint)
                    c.drawText(h,x+6f,y+16f,bold)
                    x+=widths[i]
                }
                y+=25f
            }
            fun finishPage() { page?.let { pdf.finishPage(it) }; page=null; canvas=null }
            fun drawRow(date:String,narration:String,debit:String,credit:String,balance:String) {
                if(y>pageHeight-58f) { finishPage(); startPage() }
                val c=canvas!!
                val values=listOf(date,narration,debit,credit,balance)
                var x=margin
                values.forEachIndexed { i,value ->
                    c.drawRect(x,y,x+widths[i],y+23f,linePaint)
                    val p=Paint(paint).apply { textSize=9f; if(i>=2) textAlign=Paint.Align.RIGHT }
                    val maxTextWidth=widths[i]-12f
                    var shown=value
                    while(shown.length>3 && p.measureText(shown)>maxTextWidth) shown=shown.dropLast(1)
                    c.drawText(shown,if(i>=2) x+widths[i]-6f else x+6f,y+15f,p)
                    x+=widths[i]
                }
                y+=23f
            }
            startPage()
            drawRow(dateFormat.format(Date(entries.firstOrNull()?.first ?: System.currentTimeMillis())),"Opening Balance","—","—","0.00")
            var running=0.0
            entries.forEach { entry ->
                if(entry.third) running+=entry.second.second else running-=entry.second.second
                drawRow(
                    dateFormat.format(Date(entry.first)),
                    entry.second.first,
                    if(entry.third) money(entry.second.second) else "",
                    if(entry.third) "" else money(entry.second.second),
                    money(running)+(if(running>0.009) " Dr" else if(running < -0.009) " Cr" else "")
                )
            }
            if(y>pageHeight-90f) { finishPage(); startPage() }
            val c=canvas!!
            y+=12f
            c.drawText("Debit total: ${money(totalDebit)}",margin+5f,y,Paint(bold))
            c.drawText("Credit total: ${money(totalCredit)}",margin+220f,y,Paint(bold))
            c.drawText("Opening Balance: 0.00",pageWidth-margin-280f,y,Paint(paint))
            y+=18f
            c.drawText("Closing Balance: ${money(closingBalance)}",pageWidth-margin-280f,y,Paint(bold))
            finishPage()
            val folder=File(cacheDir,"invoices").apply{mkdirs()}
            val out=File(folder,"${buyer.name.replace(Regex("[^A-Za-z0-9_-]"),"_")}_Ledger_${System.currentTimeMillis()}.pdf")
            FileOutputStream(out).use { pdf.writeTo(it) }
            pdf.close()
            val uri=FileProvider.getUriForFile(this,"$packageName.fileprovider",out)
            val share=Intent(Intent.ACTION_SEND).apply {
                type="application/pdf"
                putExtra(Intent.EXTRA_SUBJECT,"Hosiery ledger - ${buyer.name}")
                putExtra(Intent.EXTRA_TEXT,"Gulati Enterprise • Ledger statement for ${buyer.name}")
                putExtra(Intent.EXTRA_STREAM,uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(share,"Save or share ledger PDF"))
            toast("Ledger PDF created")
        } catch(e:Exception) {
            toast("PDF creation failed: ${e.message}")
        }
    }

    private fun backupScreen() {
        baseScreen("Database backup")
        body.addView(label("Choose a date range. The backup includes current product inventory and bills, bill items and expenses from the selected dates.", 13f))
        val fmt = java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US)
        var from = java.util.Calendar.getInstance().apply { add(java.util.Calendar.DAY_OF_MONTH, -30) }
        var to = java.util.Calendar.getInstance()
        val fromText = label("From date: ${fmt.format(from.time)}", 16f)
        val toText = label("To date: ${fmt.format(to.time)}", 16f)
        val includePhotos = CheckBox(this).apply { text = "Include product/item photos in ZIP backup"; isChecked = true }
        val includePdfs = CheckBox(this).apply { text = "Include existing bill PDFs in ZIP backup"; isChecked = true }
        val includeSupplierPhotos = CheckBox(this).apply { text = "Include wholesaler purchase bill photos"; isChecked = true }
        val includeRentalPhotos = CheckBox(this).apply { text = "Include room tenant ID-proof photos"; isChecked = true }
        body.addView(label("Backup attachments", 14f)); body.addView(includePhotos); body.addView(includePdfs); body.addView(includeSupplierPhotos); body.addView(includeRentalPhotos)
        fun pick(initial: java.util.Calendar, update: (java.util.Calendar) -> Unit) {
            DatePickerDialog(this, { _, y, m, d ->
                val chosen = java.util.Calendar.getInstance().apply { set(y, m, d, 0, 0, 0); set(java.util.Calendar.MILLISECOND, 0) }
                update(chosen)
                fromText.text = "From date: ${fmt.format(from.time)}"
                toText.text = "To date: ${fmt.format(to.time)}"
            }, initial.get(java.util.Calendar.YEAR), initial.get(java.util.Calendar.MONTH), initial.get(java.util.Calendar.DAY_OF_MONTH)).show()
        }
        button("Choose FROM date", { pick(from) { from = it } }, false); body.addView(fromText)
        button("Choose TO date", { pick(to) { to = it } }, false); body.addView(toText)
        button("✉  Create backup and share by email", {
            val start = from.timeInMillis
            val end = (to.clone() as java.util.Calendar).apply {
                set(java.util.Calendar.HOUR_OF_DAY, 23); set(java.util.Calendar.MINUTE, 59)
                set(java.util.Calendar.SECOND, 59); set(java.util.Calendar.MILLISECOND, 999)
            }
            if (start > end.timeInMillis) { toast("From date must be before To date"); return@button }
            val savePhotos = includePhotos.isChecked
            val savePdfs = includePdfs.isChecked
            val saveSupplierPhotos = includeSupplierPhotos.isChecked
            val saveRentalPhotos = includeRentalPhotos.isChecked
            lifecycleScope.launch {
                try {
                    val file = withContext(Dispatchers.IO) {
                        val products = dao.allProducts()
                        val invoices = dao.invoicesBetween(start, end.timeInMillis)
                        val expenses = dao.expenses(start, end.timeInMillis)
                        val lines = invoices.flatMap { dao.invoiceItems(it.id) }
                        val json = JSONObject().put("app", SHOP_NAME).put("backupCreatedAt", System.currentTimeMillis())
                            .put("from", fmt.format(from.time)).put("to", fmt.format(to.time))
                        json.put("products", JSONArray().apply { products.forEach { put(JSONObject().put("id",it.id).put("barcode",it.barcode).put("name",it.name).put("brand",it.brand).put("size",it.size).put("purchasePrice",it.purchasePrice).put("sellingPrice",it.sellingPrice).put("stock",it.stock).put("hasImage", savePhotos && !it.imagePath.isNullOrBlank() && File(it.imagePath).exists())) } })
                        json.put("invoices", JSONArray().apply { invoices.forEach { put(JSONObject().put("id",it.id).put("createdAt",it.createdAt).put("invoiceNo",it.invoiceNo).put("customerName",it.customerName).put("customerPhone",it.customerPhone).put("subtotal",it.subtotal).put("discount",it.discount).put("gstPercent",it.gstPercent).put("total",it.total).put("paymentMode",it.paymentMode).put("pdfPath",if (savePdfs && File(it.pdfPath).exists()) "invoice_pdfs/${it.id}.pdf" else "").put("hasPdf",savePdfs && File(it.pdfPath).isFile)) } })
                        json.put("invoiceItems", JSONArray().apply { lines.forEach { put(JSONObject().put("id",it.id).put("invoiceId",it.invoiceId).put("productId",it.productId).put("barcode",it.barcode).put("productName",it.productName).put("size",it.size).put("quantity",it.quantity).put("sellingPrice",it.sellingPrice).put("purchasePrice",it.purchasePrice).put("createdAt",it.createdAt)) } })
                        json.put("expenses", JSONArray().apply { expenses.forEach { put(JSONObject().put("id",it.id).put("createdAt",it.createdAt).put("title",it.title).put("amount",it.amount).put("note",it.note)) } })
                        val wholesalers = dao.allWholesalers()
                        val supplierPurchases = wholesalers.flatMap { dao.wholesalerPurchases(it.id) }
                        val supplierPayments = wholesalers.flatMap { dao.wholesalerPayments(it.id) }
                        json.put("wholesalers", JSONArray().apply { wholesalers.forEach { put(JSONObject().put("id",it.id).put("name",it.name).put("phone",it.phone).put("note",it.note)) } })
                        json.put("wholesalerPurchases", JSONArray().apply { supplierPurchases.forEach { purchase ->
                            val files = JSONArray()
                            if (saveSupplierPhotos) JSONArray(purchase.photoPathsJson).let { paths -> for (i in 0 until paths.length()) { val path = paths.optString(i); if (path.isNotBlank() && File(path).isFile) files.put("supplier_bill_photos/purchase_${purchase.id}_${i + 1}.jpg") } }
                            put(JSONObject().put("id",purchase.id).put("wholesalerId",purchase.wholesalerId).put("purchaseDate",purchase.purchaseDate).put("billAmount",purchase.billAmount).put("billNumber",purchase.billNumber).put("note",purchase.note).put("photoFiles",files))
                        } })
                        json.put("wholesalerPayments", JSONArray().apply { supplierPayments.forEach { put(JSONObject().put("id",it.id).put("wholesalerId",it.wholesalerId).put("paymentDate",it.paymentDate).put("amount",it.amount).put("note",it.note)) } })
                        val factories = dao.allHosieryFactories()
                        val factoryBills = factories.flatMap { dao.hosieryFactoryBills(it.id) }
                        val factoryPayments = factories.flatMap { dao.hosieryFactoryPayments(it.id) }
                        val hosieryBuyers = dao.allHosieryBuyers()
                        val hosierySales = hosieryBuyers.flatMap { dao.hosierySales(it.id) }
                        val hosieryCollections = hosieryBuyers.flatMap { dao.hosieryCollections(it.id) }
                        json.put("hosieryFactories", JSONArray().apply { factories.forEach { put(JSONObject().put("id",it.id).put("name",it.name).put("phone",it.phone).put("note",it.note)) } })
                        json.put("hosieryFactoryBills", JSONArray().apply { factoryBills.forEach { put(JSONObject().put("id",it.id).put("factoryId",it.factoryId).put("billDate",it.billDate).put("amount",it.amount).put("billNumber",it.billNumber).put("note",it.note)) } })
                        json.put("hosieryFactoryPayments", JSONArray().apply { factoryPayments.forEach { put(JSONObject().put("id",it.id).put("factoryId",it.factoryId).put("paymentDate",it.paymentDate).put("amount",it.amount).put("note",it.note)) } })
                        json.put("hosieryBuyers", JSONArray().apply { hosieryBuyers.forEach { put(JSONObject().put("id",it.id).put("name",it.name).put("phone",it.phone).put("note",it.note)) } })
                        json.put("hosierySales", JSONArray().apply { hosierySales.forEach { put(JSONObject().put("id",it.id).put("buyerId",it.buyerId).put("billDate",it.billDate).put("amount",it.amount).put("billNumber",it.billNumber).put("note",it.note)) } })
                        json.put("hosieryCollections", JSONArray().apply { hosieryCollections.forEach { put(JSONObject().put("id",it.id).put("buyerId",it.buyerId).put("collectionDate",it.collectionDate).put("amount",it.amount).put("discount",it.discount).put("note",it.note)) } })
                        val oilSuppliers=dao.allOilSuppliers()
                        val oilPurchases=oilSuppliers.flatMap{dao.oilPurchases(it.id)}
                        val oilSupplierPayments=oilSuppliers.flatMap{dao.oilSupplierPayments(it.id)}
                        val oilCustomers=dao.allOilCustomers()
                        val oilSales=oilCustomers.flatMap{dao.oilSales(it.id)}
                        val oilCollections=oilCustomers.flatMap{dao.oilCollections(it.id)}
                        val oilReturns=oilCustomers.flatMap{dao.oilReturns(it.id)}
                        json.put("oilSuppliers",JSONArray().apply{oilSuppliers.forEach{put(JSONObject().put("id",it.id).put("name",it.name).put("phone",it.phone).put("note",it.note))}})
                        json.put("oilPurchases",JSONArray().apply{oilPurchases.forEach{put(JSONObject().put("id",it.id).put("supplierId",it.supplierId).put("purchaseDate",it.purchaseDate).put("amount",it.amount).put("billNumber",it.billNumber).put("note",it.note).put("purchaseType",it.purchaseType))}})
                        json.put("oilSupplierPayments",JSONArray().apply{oilSupplierPayments.forEach{put(JSONObject().put("id",it.id).put("supplierId",it.supplierId).put("paymentDate",it.paymentDate).put("amount",it.amount).put("note",it.note).put("paymentType",it.paymentType).put("rebateAmount",it.rebateAmount))}})
                        json.put("oilCustomers",JSONArray().apply{oilCustomers.forEach{put(JSONObject().put("id",it.id).put("name",it.name).put("phone",it.phone).put("note",it.note))}})
                        json.put("oilSales",JSONArray().apply{oilSales.forEach{put(JSONObject().put("id",it.id).put("customerId",it.customerId).put("saleDate",it.saleDate).put("amount",it.amount).put("billNumber",it.billNumber).put("note",it.note).put("saleType",it.saleType))}})
                        json.put("oilCollections",JSONArray().apply{oilCollections.forEach{put(JSONObject().put("id",it.id).put("customerId",it.customerId).put("collectionDate",it.collectionDate).put("amount",it.amount).put("note",it.note).put("collectionType",it.collectionType))}})
                        json.put("oilReturns",JSONArray().apply{oilReturns.forEach{put(JSONObject().put("id",it.id).put("customerId",it.customerId).put("returnDate",it.returnDate).put("amount",it.amount).put("billNumber",it.billNumber).put("note",it.note).put("returnType",it.returnType))}})


                        val rentalRooms = dao.allRentalRooms()
                        val rentalTenants = rentalRooms.flatMap { dao.tenantsForRoom(it.id) }
                        val rentalRentPayments = rentalTenants.flatMap { dao.rentPayments(it.id) }
                        val rentalBills = rentalTenants.flatMap { dao.rentalElectricityBills(it.id) }
                        val rentalPowerPayments = rentalBills.flatMap { dao.rentalElectricityPayments(it.id) }
                        json.put("rentalRooms", JSONArray().apply { rentalRooms.forEach { put(JSONObject().put("id",it.id).put("roomName",it.roomName).put("createdAt",it.createdAt)) } })
                        json.put("roomTenants", JSONArray().apply { rentalTenants.forEach { t -> put(JSONObject().put("id",t.id).put("roomId",t.roomId).put("name",t.name).put("phone",t.phone).put("address",t.address).put("monthlyRent",t.monthlyRent).put("persons",t.persons).put("startDate",t.startDate).put("endDate",t.endDate ?: JSONObject.NULL).put("notes",t.notes).put("active",t.active).put("idProofFile",if(saveRentalPhotos && !t.idProofPath.isNullOrBlank() && File(t.idProofPath).isFile) "rental_id_proofs/tenant_${t.id}.jpg" else "")) } })
                        json.put("rentPayments", JSONArray().apply { rentalRentPayments.forEach { put(JSONObject().put("id",it.id).put("tenantId",it.tenantId).put("paymentDate",it.paymentDate).put("amount",it.amount).put("note",it.note)) } })
                        json.put("rentalElectricityBills", JSONArray().apply { rentalBills.forEach { b -> put(JSONObject().put("id",b.id).put("tenantId",b.tenantId).put("billDate",b.billDate).put("previousReading",b.previousReading).put("currentReading",b.currentReading).put("units",b.units).put("amount",b.amount).put("manualAmount",b.manualAmount).put("note",b.note)) } })
                        json.put("rentalElectricityPayments", JSONArray().apply { rentalPowerPayments.forEach { put(JSONObject().put("id",it.id).put("billId",it.billId).put("paymentDate",it.paymentDate).put("amount",it.amount).put("note",it.note)) } })

                        val dir = File(cacheDir, "backups").apply { mkdirs() }
                        val out = File(dir, "Gulati_Backup_${fmt.format(from.time)}_to_${fmt.format(to.time)}.zip")
                        ZipOutputStream(FileOutputStream(out)).use { z ->
                            z.putNextEntry(java.util.zip.ZipEntry("backup.json"))
                            z.write(json.toString(2).toByteArray(Charsets.UTF_8))
                            z.closeEntry()
                            products.forEach { product ->
                                val imageFile = if (savePhotos) product.imagePath?.let { File(it) } else null
                                if (imageFile != null && imageFile.exists() && imageFile.isFile) {
                                    z.putNextEntry(java.util.zip.ZipEntry("product_images/" + product.id + ".jpg"))
                                    imageFile.inputStream().use { it.copyTo(z) }
                                    z.closeEntry()
                                }
                            }
                            if (saveSupplierPhotos) supplierPurchases.forEach { purchase ->
                                val paths = JSONArray(purchase.photoPathsJson)
                                for (i in 0 until paths.length()) {
                                    val photo = File(paths.optString(i))
                                    if (photo.isFile) {
                                        z.putNextEntry(java.util.zip.ZipEntry("supplier_bill_photos/purchase_${purchase.id}_${i + 1}.jpg"))
                                        photo.inputStream().use { it.copyTo(z) }; z.closeEntry()
                                    }
                                }
                            }

                            if (saveRentalPhotos) rentalTenants.forEach { tenant ->
                                val photo = tenant.idProofPath?.let { File(it) }
                                if (photo != null && photo.isFile) {
                                    z.putNextEntry(java.util.zip.ZipEntry("rental_id_proofs/tenant_${tenant.id}.jpg"))
                                    photo.inputStream().use { it.copyTo(z) }; z.closeEntry()
                                }
                            }
                            if (savePdfs) invoices.forEach { invoice ->
                                val pdf = File(invoice.pdfPath)
                                if (pdf.isFile) {
                                    z.putNextEntry(java.util.zip.ZipEntry("invoice_pdfs/${invoice.id}.pdf"))
                                    pdf.inputStream().use { it.copyTo(z) }
                                    z.closeEntry()
                                }
                            }
                        }
                        out
                    }
                    val uri = FileProvider.getUriForFile(this@MainActivity, "$packageName.fileprovider", file)
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "application/zip"; putExtra(Intent.EXTRA_SUBJECT, "Gulati Footwear database backup")
                        putExtra(Intent.EXTRA_TEXT, "Backup: ${fmt.format(from.time)} to ${fmt.format(to.time)}")
                        putExtra(Intent.EXTRA_STREAM, uri); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    startActivity(Intent.createChooser(send, "Send database backup"))
                } catch (e: Exception) { toast("Backup failed: ${e.message}") }
            }
        })
        button("↻  Restore backup from ZIP", { restoreZipPicker.launch(arrayOf("application/zip", "application/x-zip-compressed", "*/*")) }, false)
        body.addView(label("Restore replaces current products, bills and expenses. Make a backup before restoring. Photos and PDFs are restored only if included in the ZIP.", 12f))
    }


    private fun confirmAndRestoreBackup(uri: Uri) {
        lifecycleScope.launch {
            try {
                val parsed = withContext(Dispatchers.IO) {
                    val entries = HashMap<String, ByteArray>()
                    var totalBytes = 0L
                    ZipInputStream(contentResolver.openInputStream(uri) ?: error("Cannot open ZIP")).use { zip ->
                        while (true) {
                            val entry = zip.nextEntry ?: break
                            if (!entry.isDirectory) {
                                val name = entry.name
                                if (name == "backup.json" || (name.startsWith("product_images/") && name.endsWith(".jpg")) || (name.startsWith("invoice_pdfs/") && name.endsWith(".pdf")) || (name.startsWith("supplier_bill_photos/") && name.endsWith(".jpg")) || (name.startsWith("rental_id_proofs/") && name.endsWith(".jpg"))) {
                                    val bytes = zip.readBytes()
                                    totalBytes += bytes.size
                                    require(totalBytes <= 150L * 1024L * 1024L) { "Backup exceeds 150 MB" }
                                    entries[name] = bytes
                                }
                            }
                            zip.closeEntry()
                        }
                    }
                    val json = JSONObject(String(entries["backup.json"] ?: error("backup.json is missing"), Charsets.UTF_8))
                    require(json.optString("app") == SHOP_NAME) { "Not a Gulati Footwear backup" }
                    val counts = intArrayOf(json.getJSONArray("products").length(), json.getJSONArray("invoices").length(),
                        json.optJSONArray("invoiceItems")?.length() ?: 0, json.optJSONArray("expenses")?.length() ?: 0,
                        json.optJSONArray("wholesalers")?.length() ?: 0, json.optJSONArray("wholesalerPurchases")?.length() ?: 0,
                        json.optJSONArray("wholesalerPayments")?.length() ?: 0,
                        json.optJSONArray("hosieryFactories")?.length() ?: 0, json.optJSONArray("hosieryFactoryBills")?.length() ?: 0,
                        json.optJSONArray("hosieryFactoryPayments")?.length() ?: 0, json.optJSONArray("hosieryBuyers")?.length() ?: 0,
                        json.optJSONArray("hosierySales")?.length() ?: 0, json.optJSONArray("hosieryCollections")?.length() ?: 0,
                        json.optJSONArray("oilSuppliers")?.length() ?: 0, json.optJSONArray("oilPurchases")?.length() ?: 0, json.optJSONArray("oilSupplierPayments")?.length() ?: 0,
                        json.optJSONArray("oilCustomers")?.length() ?: 0, json.optJSONArray("oilSales")?.length() ?: 0, json.optJSONArray("oilCollections")?.length() ?: 0, json.optJSONArray("oilReturns")?.length() ?: 0)
                    Triple(json, entries, counts)
                }
                val json = parsed.first
                val counts = parsed.third
                AlertDialog.Builder(this@MainActivity).setTitle("Replace current data?")
                    .setMessage("Products: " + counts[0] + "\nBills: " + counts[1] + "\nBill items: " + counts[2] + "\nExpenses: " + counts[3] +
                        "\nWholesalers: " + counts[4] + "\nSupplier purchase bills: " + counts[5] + "\nSupplier payments: " + counts[6] +
                        "\nHosiery factories: " + counts[7] + "\nFactory cloth bills: " + counts[8] + "\nFactory payments: " + counts[9] +
                        "\nHosiery wholesalers: " + counts[10] + "\nHosiery sales bills: " + counts[11] + "\nMoney collections: " + counts[12] +
                        "\nOil suppliers: " + counts[13] + "\nChemical purchase bills: " + counts[14] + "\nSupplier payments: " + counts[15] + "\nOil customers: " + counts[16] + "\nChemical sales bills: " + counts[17] + "\nCustomer collections: " + counts[18] + "\nCustomer returns: " + counts[19] +
                        "\n\nRestoring replaces the current data. Please make a backup of current data first.")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Restore") { _, _ ->
                        lifecycleScope.launch {
                            try {
                                withContext(Dispatchers.IO) {
                                    val products = ArrayList<Product>()
                                    val productArray = json.getJSONArray("products")
                                    val imageDir = File(filesDir, "product_images").apply { mkdirs() }
                                    for (i in 0 until productArray.length()) {
                                        val x = productArray.getJSONObject(i)
                                        val id = x.getLong("id")
                                        val image = parsed.second["product_images/" + id + ".jpg"]
                                        val imagePath = if (image != null && image.isNotEmpty()) {
                                            val target = File(imageDir, "restored_" + id + ".jpg")
                                            FileOutputStream(target).use { it.write(image) }
                                            target.absolutePath
                                        } else null
                                        products.add(Product(id = id, barcode = x.getString("barcode"), name = x.getString("name"),
                                            size = x.optString("size", ""), brand = x.optString("brand", ""),
                                            purchasePrice = x.optDouble("purchasePrice", 0.0), sellingPrice = x.optDouble("sellingPrice", 0.0),
                                            stock = x.optInt("stock", 0), imagePath = imagePath))
                                    }
                                    val invoices = ArrayList<Invoice>()
                                    val invoiceArray = json.getJSONArray("invoices")
                                    val restoredPdfDir = File(filesDir, "invoice_pdfs").apply { mkdirs() }
                                    for (i in 0 until invoiceArray.length()) {
                                        val x = invoiceArray.getJSONObject(i)
                                        val id = x.getLong("id")
                                        val pdfBytes = parsed.second["invoice_pdfs/" + id + ".pdf"]
                                        val restoredPdfPath = if (pdfBytes != null && pdfBytes.isNotEmpty()) {
                                            val target = File(restoredPdfDir, "restored_" + id + ".pdf")
                                            FileOutputStream(target).use { it.write(pdfBytes) }
                                            target.absolutePath
                                        } else ""
                                        invoices.add(Invoice(id = id, createdAt = x.getLong("createdAt"),
                                            invoiceNo = x.getString("invoiceNo"), customerName = x.optString("customerName", ""),
                                            customerPhone = x.optString("customerPhone", ""), subtotal = x.optDouble("subtotal", 0.0),
                                            discount = x.optDouble("discount", 0.0), gstPercent = x.optDouble("gstPercent", 0.0),
                                            total = x.optDouble("total", 0.0), paymentMode = x.optString("paymentMode", "Cash"),
                                            pdfPath = restoredPdfPath))
                                    }
                                    val items = ArrayList<InvoiceItem>()
                                    val itemArray = json.optJSONArray("invoiceItems") ?: JSONArray()
                                    for (i in 0 until itemArray.length()) {
                                        val x = itemArray.getJSONObject(i)
                                        items.add(InvoiceItem(id = x.getLong("id"), invoiceId = x.getLong("invoiceId"),
                                            createdAt = x.getLong("createdAt"), productId = x.getLong("productId"),
                                            barcode = x.getString("barcode"), productName = x.getString("productName"),
                                            size = x.optString("size", ""), quantity = x.optInt("quantity", 0),
                                            sellingPrice = x.optDouble("sellingPrice", 0.0), purchasePrice = x.optDouble("purchasePrice", 0.0)))
                                    }
                                    val expenses = ArrayList<ShopExpense>()
                                    val expenseArray = json.optJSONArray("expenses") ?: JSONArray()
                                    for (i in 0 until expenseArray.length()) {
                                        val x = expenseArray.getJSONObject(i)
                                        expenses.add(ShopExpense(id = x.getLong("id"), createdAt = x.getLong("createdAt"),
                                            title = x.getString("title"), amount = x.optDouble("amount", 0.0), note = x.optString("note", "")))
                                    }
                                    val wholesalers = ArrayList<Wholesaler>()
                                    val supplierArray = json.optJSONArray("wholesalers") ?: JSONArray()
                                    for (i in 0 until supplierArray.length()) {
                                        val x = supplierArray.getJSONObject(i)
                                        wholesalers.add(Wholesaler(id=x.getLong("id"), name=x.getString("name"), phone=x.optString("phone",""), note=x.optString("note","")))
                                    }
                                    val supplierPurchases = ArrayList<WholesalerPurchase>()
                                    val purchaseArray = json.optJSONArray("wholesalerPurchases") ?: JSONArray()
                                    for (i in 0 until purchaseArray.length()) {
                                        val x = purchaseArray.getJSONObject(i)
                                        val purchaseId = x.getLong("id")
                                        val photoNames = x.optJSONArray("photoFiles") ?: JSONArray()
                                        val restoredPhotoPaths = JSONArray()
                                        val supplierPhotoDir = File(filesDir, "supplier_bill_photos").apply { mkdirs() }
                                        for (p in 0 until photoNames.length()) {
                                            val entryName = photoNames.optString(p)
                                            val bytes = parsed.second[entryName]
                                            if (bytes != null && bytes.isNotEmpty()) {
                                                val target = File(supplierPhotoDir, "restored_purchase_${purchaseId}_${p + 1}.jpg")
                                                FileOutputStream(target).use { it.write(bytes) }
                                                restoredPhotoPaths.put(target.absolutePath)
                                            }
                                        }
                                        supplierPurchases.add(WholesalerPurchase(id=purchaseId, wholesalerId=x.getLong("wholesalerId"), purchaseDate=x.getLong("purchaseDate"), billAmount=x.optDouble("billAmount",0.0), billNumber=x.optString("billNumber",""), note=x.optString("note",""), photoPathsJson=restoredPhotoPaths.toString()))
                                    }
                                    val supplierPayments = ArrayList<WholesalerPayment>()
                                    val paymentArray = json.optJSONArray("wholesalerPayments") ?: JSONArray()
                                    for (i in 0 until paymentArray.length()) {
                                        val x = paymentArray.getJSONObject(i)
                                        supplierPayments.add(WholesalerPayment(id=x.getLong("id"), wholesalerId=x.getLong("wholesalerId"), paymentDate=x.getLong("paymentDate"), amount=x.optDouble("amount",0.0), note=x.optString("note","")))
                                    }

                                    val factories = ArrayList<HosieryFactory>()
                                    val factoryArray = json.optJSONArray("hosieryFactories") ?: JSONArray()
                                    for (i in 0 until factoryArray.length()) { val x=factoryArray.getJSONObject(i); factories.add(HosieryFactory(id=x.getLong("id"),name=x.getString("name"),phone=x.optString("phone",""),note=x.optString("note",""))) }
                                    val factoryBills = ArrayList<HosieryFactoryBill>()
                                    val factoryBillArray = json.optJSONArray("hosieryFactoryBills") ?: JSONArray()
                                    for (i in 0 until factoryBillArray.length()) { val x=factoryBillArray.getJSONObject(i); factoryBills.add(HosieryFactoryBill(id=x.getLong("id"),factoryId=x.getLong("factoryId"),billDate=x.getLong("billDate"),amount=x.optDouble("amount",0.0),billNumber=x.optString("billNumber",""),note=x.optString("note",""))) }
                                    val factoryPayments = ArrayList<HosieryFactoryPayment>()
                                    val factoryPaymentArray = json.optJSONArray("hosieryFactoryPayments") ?: JSONArray()
                                    for (i in 0 until factoryPaymentArray.length()) { val x=factoryPaymentArray.getJSONObject(i); factoryPayments.add(HosieryFactoryPayment(id=x.getLong("id"),factoryId=x.getLong("factoryId"),paymentDate=x.getLong("paymentDate"),amount=x.optDouble("amount",0.0),note=x.optString("note",""))) }
                                    val buyers = ArrayList<HosieryBuyer>()
                                    val buyerArray = json.optJSONArray("hosieryBuyers") ?: JSONArray()
                                    for (i in 0 until buyerArray.length()) { val x=buyerArray.getJSONObject(i); buyers.add(HosieryBuyer(id=x.getLong("id"),name=x.getString("name"),phone=x.optString("phone",""),note=x.optString("note",""))) }
                                    val sales = ArrayList<HosierySale>()
                                    val salesArray = json.optJSONArray("hosierySales") ?: JSONArray()
                                    for (i in 0 until salesArray.length()) { val x=salesArray.getJSONObject(i); sales.add(HosierySale(id=x.getLong("id"),buyerId=x.getLong("buyerId"),billDate=x.getLong("billDate"),amount=x.optDouble("amount",0.0),billNumber=x.optString("billNumber",""),note=x.optString("note",""))) }
                                    val collections = ArrayList<HosieryCollection>()
                                    val collectionArray = json.optJSONArray("hosieryCollections") ?: JSONArray()
                                    for (i in 0 until collectionArray.length()) { val x=collectionArray.getJSONObject(i); collections.add(HosieryCollection(id=x.getLong("id"),buyerId=x.getLong("buyerId"),collectionDate=x.getLong("collectionDate"),amount=x.optDouble("amount",0.0),discount=x.optDouble("discount",0.0),note=x.optString("note",""))) }

                                    val oilSuppliers=ArrayList<OilSupplier>()
                                    val oilSupplierArray=json.optJSONArray("oilSuppliers") ?: JSONArray()
                                    for(i in 0 until oilSupplierArray.length()){val x=oilSupplierArray.getJSONObject(i);oilSuppliers.add(OilSupplier(id=x.getLong("id"),name=x.getString("name"),phone=x.optString("phone",""),note=x.optString("note","")))}
                                    val oilPurchases=ArrayList<OilPurchase>()
                                    val oilPurchaseArray=json.optJSONArray("oilPurchases") ?: JSONArray()
                                    for(i in 0 until oilPurchaseArray.length()){val x=oilPurchaseArray.getJSONObject(i);oilPurchases.add(OilPurchase(id=x.getLong("id"),supplierId=x.getLong("supplierId"),purchaseDate=x.getLong("purchaseDate"),amount=x.optDouble("amount",0.0),billNumber=x.optString("billNumber",""),note=x.optString("note",""),purchaseType=x.optString("purchaseType","Bill")))}
                                    val oilSupplierPayments=ArrayList<OilSupplierPayment>()
                                    val oilSupplierPaymentArray=json.optJSONArray("oilSupplierPayments") ?: JSONArray()
                                    for(i in 0 until oilSupplierPaymentArray.length()){val x=oilSupplierPaymentArray.getJSONObject(i);oilSupplierPayments.add(OilSupplierPayment(id=x.getLong("id"),supplierId=x.getLong("supplierId"),paymentDate=x.getLong("paymentDate"),amount=x.optDouble("amount",0.0),note=x.optString("note",""),paymentType=x.optString("paymentType","Bill"),rebateAmount=x.optDouble("rebateAmount",0.0)))}
                                    val oilCustomers=ArrayList<OilCustomer>()
                                    val oilCustomerArray=json.optJSONArray("oilCustomers") ?: JSONArray()
                                    for(i in 0 until oilCustomerArray.length()){val x=oilCustomerArray.getJSONObject(i);oilCustomers.add(OilCustomer(id=x.getLong("id"),name=x.getString("name"),phone=x.optString("phone",""),note=x.optString("note","")))}
                                    val oilSales=ArrayList<OilSale>()
                                    val oilSaleArray=json.optJSONArray("oilSales") ?: JSONArray()
                                    for(i in 0 until oilSaleArray.length()){val x=oilSaleArray.getJSONObject(i);oilSales.add(OilSale(id=x.getLong("id"),customerId=x.getLong("customerId"),saleDate=x.getLong("saleDate"),amount=x.optDouble("amount",0.0),billNumber=x.optString("billNumber",""),note=x.optString("note",""),saleType=x.optString("saleType","Bill")))}
                                    val oilCollections=ArrayList<OilCollection>()
                                    val oilCollectionArray=json.optJSONArray("oilCollections") ?: JSONArray()
                                    for(i in 0 until oilCollectionArray.length()){val x=oilCollectionArray.getJSONObject(i);oilCollections.add(OilCollection(id=x.getLong("id"),customerId=x.getLong("customerId"),collectionDate=x.getLong("collectionDate"),amount=x.optDouble("amount",0.0),note=x.optString("note",""),collectionType=x.optString("collectionType","Cash")))}

                                    val oilReturns=ArrayList<OilReturn>()
                                    val oilReturnArray=json.optJSONArray("oilReturns") ?: JSONArray()
                                    for(i in 0 until oilReturnArray.length()){val x=oilReturnArray.getJSONObject(i);oilReturns.add(OilReturn(id=x.getLong("id"),customerId=x.getLong("customerId"),returnDate=x.getLong("returnDate"),amount=x.optDouble("amount",0.0),billNumber=x.optString("billNumber",""),note=x.optString("note",""),returnType=x.optString("returnType","Bill")))}

                                    val rentalRooms = ArrayList<RentalRoom>()
                                    val rentalRoomArray = json.optJSONArray("rentalRooms") ?: JSONArray()
                                    for (i in 0 until rentalRoomArray.length()) { val x=rentalRoomArray.getJSONObject(i); rentalRooms.add(RentalRoom(id=x.getLong("id"),roomName=x.getString("roomName"),createdAt=x.optLong("createdAt",System.currentTimeMillis()))) }
                                    val roomTenants = ArrayList<RoomTenant>()
                                    val tenantArray = json.optJSONArray("roomTenants") ?: JSONArray()
                                    val proofDir = File(filesDir,"rental_id_proofs").apply { mkdirs() }
                                    for (i in 0 until tenantArray.length()) {
                                        val x=tenantArray.getJSONObject(i); val tid=x.getLong("id")
                                        val proofName=x.optString("idProofFile",""); val proofBytes=if(proofName.isNotBlank()) parsed.second[proofName] else null
                                        val proofPath=if(proofBytes!=null && proofBytes.isNotEmpty()) { val target=File(proofDir,"restored_tenant_${tid}.jpg"); FileOutputStream(target).use{it.write(proofBytes)}; target.absolutePath } else null
                                        roomTenants.add(RoomTenant(id=tid,roomId=x.getLong("roomId"),name=x.getString("name"),phone=x.optString("phone",""),address=x.optString("address",""),idProofPath=proofPath,monthlyRent=x.optDouble("monthlyRent",0.0),persons=x.optInt("persons",1),startDate=x.getLong("startDate"),endDate=if(x.isNull("endDate")) null else x.optLong("endDate"),notes=x.optString("notes",""),active=x.optBoolean("active",true)))
                                    }
                                    val rentPayments=ArrayList<RentPayment>()
                                    val rentArray=json.optJSONArray("rentPayments") ?: JSONArray()
                                    for(i in 0 until rentArray.length()){val x=rentArray.getJSONObject(i);rentPayments.add(RentPayment(id=x.getLong("id"),tenantId=x.getLong("tenantId"),paymentDate=x.getLong("paymentDate"),amount=x.optDouble("amount",0.0),note=x.optString("note","")))}
                                    val rentalBills=ArrayList<RentalElectricityBill>()
                                    val rentalBillArray=json.optJSONArray("rentalElectricityBills") ?: JSONArray()
                                    for(i in 0 until rentalBillArray.length()){val x=rentalBillArray.getJSONObject(i);rentalBills.add(RentalElectricityBill(id=x.getLong("id"),tenantId=x.getLong("tenantId"),billDate=x.getLong("billDate"),previousReading=x.optDouble("previousReading",0.0),currentReading=x.optDouble("currentReading",0.0),units=x.optDouble("units",0.0),amount=x.optDouble("amount",0.0),manualAmount=x.optBoolean("manualAmount",false),note=x.optString("note","")))}
                                    val rentalPowerPayments=ArrayList<RentalElectricityPayment>()
                                    val rentalPowerArray=json.optJSONArray("rentalElectricityPayments") ?: JSONArray()
                                    for(i in 0 until rentalPowerArray.length()){val x=rentalPowerArray.getJSONObject(i);rentalPowerPayments.add(RentalElectricityPayment(id=x.getLong("id"),billId=x.getLong("billId"),paymentDate=x.getLong("paymentDate"),amount=x.optDouble("amount",0.0),note=x.optString("note","")))}

                                    dao.replaceAllData(products, invoices, items, expenses, wholesalers, supplierPurchases, supplierPayments, factories, factoryBills, factoryPayments, buyers, sales, collections, oilSuppliers, oilPurchases, oilSupplierPayments, oilCustomers, oilSales, oilCollections, oilReturns, rentalRooms, roomTenants, rentPayments, rentalBills, rentalPowerPayments)
                                }
                                toast("Backup restored successfully")
                                showHome()
                            } catch (e: Exception) {
                                toast("Restore failed: " + (e.message ?: "Invalid backup"))
                            }
                        }
                    }.show()
            } catch (e: Exception) {
                toast("Cannot read backup: " + (e.message ?: "Invalid ZIP"))
            }
        }
    }

    override fun onBackPressed() {
        if (currentScreen != "Gulati Footwear") {
            currentBackAction?.invoke() ?: showHome()
        } else super.onBackPressed()
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_LONG).show()

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val result = IntentIntegrator.parseActivityResult(requestCode, resultCode, data)
        if (result != null && !result.contents.isNullOrBlank()) handleBarcode(result.contents)
    }
}

class ScanContractCompat : androidx.activity.result.contract.ActivityResultContract<Int, String?>() {
    override fun createIntent(context: android.content.Context, input: Int): Intent =
        IntentIntegrator(context as AppCompatActivity).setDesiredBarcodeFormats(IntentIntegrator.ALL_CODE_TYPES)
            .setPrompt("Scan footwear barcode").setBeepEnabled(true).setOrientationLocked(false).createScanIntent()
    override fun parseResult(resultCode: Int, intent: Intent?): String? {
        if (resultCode != Activity.RESULT_OK || intent == null) return null
        return IntentIntegrator.parseActivityResult(IntentIntegrator.REQUEST_CODE, resultCode, intent)?.contents
    }
}
