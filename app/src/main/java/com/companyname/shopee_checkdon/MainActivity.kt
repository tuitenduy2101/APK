package com.companyname.shopee_checkdon

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val store = Store(filesDir, getSharedPreferences("Preferences", MODE_PRIVATE))
        setContent { MaterialTheme { MainPage(store) } }
    }
}

private fun colorOf(name: String): Color = when (name) {
    "LightGreen" -> Color(0xFF90EE90)
    "LightPink" -> Color(0xFFFFB6C1)
    "LightYellow" -> Color(0xFFFFFFE0)
    "MediumVioletRed" -> Color(0xFFC71585)
    else -> Color.Transparent
}

private val reK = Regex("(?i)^[0-9]+([.,][0-9]+)?k$")
private val rePhoneTok = Regex("^[0-9]{9,12}$")

/** Mỗi dòng: mvđ, sđt, ghi chú, giá tiền (cách nhau dấu cách). Giá có chữ k, nằm giữa hoặc cuối ghi chú. SPX không cần sđt. */
private fun parseList(text: String): List<Order> = text.lines().map { it.trim() }.filter { it.isNotEmpty() }.map { line ->
    val t = line.split(Regex("\\s+")).toMutableList()
    val code = t.removeAt(0).uppercase()
    var phone = ""
    if (t.isNotEmpty() && rePhoneTok.matches(t[0])) phone = t.removeAt(0)
    val pi = t.indexOfFirst { reK.matches(it) }
    var price = ""
    if (pi >= 0) price = t.removeAt(pi)
    Order(code, phone, ghiChu = t.joinToString(" "), giaTien = price)
}

@Composable
fun MainPage(store: Store) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val orders = remember { mutableStateListOf<Order>().also { it.addAll(store.load()) } }
    var code by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var editIndex by remember { mutableIntStateOf(-1) }
    var delayMs by remember { mutableIntStateOf(store.delayMs) }
    var showList by remember { mutableStateOf(false) }
    var showDelay by remember { mutableStateOf(false) }
    var showClear by remember { mutableStateOf(false) }
    var exportText by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var toastMsg by remember { mutableStateOf<String?>(null) }

    fun toast(msg: String) { toastMsg = msg; scope.launch { delay(2000); if (toastMsg == msg) toastMsg = null } }
    fun copy(label: String, text: String, msg: String) {
        (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText(label, text))
        toast(msg)
    }
    fun persist() = store.save(orders.toList())

    suspend fun recheck(i: Int) {
        val o = orders.getOrNull(i) ?: return
        orders[i] = o.copy(tinhTrangDonHang = "Đang kiểm tra...")
        val r = Tracker.check(o.maVanDon, o.soDienThoai)
        val idx = orders.indexOfFirst { it.maVanDon == o.maVanDon && it.soDienThoai == o.soDienThoai }
        if (idx >= 0) orders[idx] = orders[idx].copy(tinhTrangDonHang = r.text, mauNen = r.color)
        persist()
    }

    Column(Modifier.fillMaxSize().background(Color.White).statusBarsPadding().padding(8.dp)) {
        // --- Nhập liệu ---
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(code, { code = it }, Modifier.weight(1f), label = { Text("Mã vận đơn:") },
                placeholder = { Text("Nhập mã vận đơn") }, singleLine = true)
            TextButton({
                val cb = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                code = cb.primaryClip?.getItemAt(0)?.text?.toString()?.trim().orEmpty()
            }) { Text("Paste") }
            TextButton({ code = "" }) { Text("Xoá") }
        }
        Row {
            OutlinedTextField(phone, { phone = it }, Modifier.weight(1f), label = { Text("Số điện thoại:") },
                placeholder = { Text("Nhập SĐT") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone))
            Spacer(Modifier.width(6.dp))
            OutlinedTextField(note, { note = it }, Modifier.weight(1f), label = { Text("Ghi chú:") },
                placeholder = { Text("Nhập ghi chú") }, singleLine = true)
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Button(enabled = !busy, onClick = {
                val c = code.trim().uppercase()
                if (c.isEmpty()) { toast("Vui lòng nhập mã vận đơn"); return@Button }
                scope.launch {
                    busy = true
                    val o = Order(c, phone.trim(), ghiChu = note.trim())
                    orders.add(o); code = ""; phone = ""; note = ""
                    recheck(orders.size - 1)
                    busy = false
                }
            }) { Text("Thêm mã") }
            Button(enabled = !busy, onClick = {
                scope.launch {
                    if (orders.isEmpty()) { toast("Danh sách đơn hàng đang trống!"); return@launch }
                    busy = true
                    for (i in orders.indices) {
                        recheck(i)
                        if (i < orders.size - 1) { toast("Đang đợi..."); delay(delayMs.toLong()) }
                    }
                    toast("Đã cập nhật xong tất cả!")
                    busy = false
                }
            }) { Text("Cập nhật") }
            Button({ if (orders.isEmpty()) toast("Danh sách rỗng!") else showClear = true }) { Text("Xoá sạch") }
            Button({ showList = true }) { Text("Nhập list") }
            Button({
                if (orders.isEmpty()) toast("Danh sách đơn hàng đang trống!")
                else exportText = orders.joinToString("\n") {
                    listOf(it.maVanDon, it.soDienThoai, it.tinhTrangDonHang, it.ghiChu, it.giaTien).filter { s -> s.isNotBlank() }.joinToString(" ")
                }
            }) { Text("Lấy data") }
            Button({ showDelay = true }) { Text("Set delay") }
        }
        Spacer(Modifier.height(6.dp))

        // --- Bảng đơn hàng ---
        val hs = rememberScrollState()
        Column(Modifier.weight(1f).horizontalScroll(hs)) {
            Row(Modifier.background(Color(0xFFE0E0E0))) {
                Cell("TT", 40); Cell("Mã Vận Đơn", 150, true); Cell("Số điện thoại", 110, true)
                Cell("Tình trạng đơn hàng", 260, true); Cell("Ghi chú", 140, true); Cell("Giá tiền", 80, true); Cell("Thao Tác", 170, true)
            }
            LazyColumn {
                itemsIndexed(orders) { i, o ->
                    Row(Modifier.background(colorOf(o.mauNen)), verticalAlignment = Alignment.CenterVertically) {
                        Cell("${i + 1}", 40)
                        Cell(o.maVanDon, 150, onClick = { copy("mvd", o.maVanDon, "Đã copy: ${o.maVanDon}") })
                        Cell(o.soDienThoai, 110)
                        Cell(o.tinhTrangDonHang, 260, onClick = {
                            copy("tt", "Thông tin đơn hàng: ${o.tinhTrangDonHang}", "Đã copy tình trạng!")
                        })
                        Cell(o.ghiChu, 140, onClick = { copy("gc", o.ghiChu, "Đã copy ghi chú!") })
                        Cell(o.giaTien, 80)
                        Row(Modifier.width(170.dp).border(0.5.dp, Color.LightGray)) {
                            TextButton(enabled = !busy, onClick = {
                                scope.launch { busy = true; recheck(i); toast("Đã check lại: ${o.maVanDon}"); busy = false }
                            }) { Text("Check lại", fontSize = 12.sp) }
                            TextButton({ orders.removeAt(i); persist() }) { Text("Xóa", fontSize = 12.sp) }
                        }
                    }
                }
            }
        }
        toastMsg?.let { Surface(color = Color(0xFF323232), shape = MaterialTheme.shapes.medium, modifier = Modifier.align(Alignment.CenterHorizontally)) {
            Text(it, color = Color.White, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        } }
    }

    // --- Popup Nhập list ---
    if (showList) {
        var txt by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { showList = false },
            title = { Text("Nhập danh sách mã vận đơn") },
            text = { Column {
                Text("Ghi chú: 1 dòng gồm mvđ, sđt, ghi chú, giá tiền cách nhau dấu cách; giá tiền vui lòng thêm chữ k, có thể nhập ở chính giữa ghi chú hoặc cuối cùng, đơn SPX không cần thiết nhập SĐT", fontSize = 12.sp)
                OutlinedTextField(txt, { txt = it }, Modifier.fillMaxWidth().height(160.dp), placeholder = { Text("Dán danh sách mã vào đây...") })
                TextButton({
                    val cb = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    txt = cb.primaryClip?.getItemAt(0)?.text?.toString().orEmpty()
                }) { Text("Dán") }
            } },
            confirmButton = { TextButton(enabled = !busy, onClick = {
                val list = parseList(txt); showList = false
                if (list.isEmpty()) { toast("Danh sách rỗng!"); return@TextButton }
                scope.launch {
                    busy = true
                    val start = orders.size
                    orders.addAll(list); persist()
                    for (i in list.indices) {
                        recheck(start + i)
                        if (i < list.size - 1) delay(delayMs.toLong())
                    }
                    toast("Đã cập nhật xong tất cả!"); busy = false
                }
            }) { Text("Thêm mã vận đơn") } },
            dismissButton = { TextButton({ showList = false }) { Text("Hủy") } })
    }

    // --- Popup Set delay ---
    if (showDelay) {
        var txt by remember { mutableStateOf(delayMs.toString()) }
        AlertDialog(onDismissRequest = { showDelay = false },
            title = { Text("Cài đặt thời gian nghỉ (Delay)") },
            text = { Column {
                Text("Đơn vị: mili-giây (Ví dụ: 2000 = 2 giây)", fontSize = 12.sp)
                OutlinedTextField(txt, { txt = it }, singleLine = true, placeholder = { Text("Nhập số ms...") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            } },
            confirmButton = { TextButton({
                val v = txt.trim().toIntOrNull()
                if (v == null || v < 0) toast("Lỗi: Vui lòng nhập đúng số (ví dụ: 1500)")
                else { delayMs = v; store.delayMs = v; showDelay = false; toast("Đã lưu thời gian nghỉ: ${v}ms") }
            }) { Text("Lưu lại") } },
            dismissButton = { TextButton({ showDelay = false }) { Text("Hủy") } })
    }

    // --- Xác nhận xoá sạch ---
    if (showClear) AlertDialog(onDismissRequest = { showClear = false },
        title = { Text("Cảnh báo") }, text = { Text("Bạn có chắc chắn muốn xóa TOÀN BỘ đơn hàng không?") },
        confirmButton = { TextButton({ orders.clear(); persist(); showClear = false }) { Text("Có") } },
        dismissButton = { TextButton({ showClear = false }) { Text("Không") } })

    // --- Dữ liệu xuất ra ---
    exportText?.let { t -> AlertDialog(onDismissRequest = { exportText = null },
        title = { Text("Dữ liệu xuất ra") },
        text = { OutlinedTextField(t, {}, Modifier.fillMaxWidth().height(220.dp), readOnly = true) },
        confirmButton = { TextButton({ copy("data", t, "Đã copy dữ liệu!"); exportText = null }) { Text("Copy") } },
        dismissButton = { TextButton({ exportText = null }) { Text("Hủy") } }) }
}

@Composable
private fun Cell(text: String, width: Int, bold: Boolean = false, onClick: (() -> Unit)? = null) {
    var m = Modifier.width(width.dp).border(0.5.dp, Color.LightGray).padding(6.dp)
    if (onClick != null) m = m.clickable { onClick() }
    Text(text, m, fontSize = 12.sp, fontWeight = if (bold) androidx.compose.ui.text.font.FontWeight.Bold else null)
}
