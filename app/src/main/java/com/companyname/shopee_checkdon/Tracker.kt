package com.companyname.shopee_checkdon

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.jsoup.Jsoup
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Kết quả tra cứu: nội dung tình trạng + tên màu nền. */
data class TrackResult(val text: String, val color: String)

object Tracker {
    private const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/156.0.0.0 Safari/537.36 Edg/156.0.0.0"
    private const val ACCEPT = "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,image/apng,*/*;q=0.8,application/signed-exchange;v=b3;q=0.7"
    private const val LANG = "vi,en-GB;q=0.9,en;q=0.8,en-US;q=0.7,vi-VN;q=0.6"

    private val reJT = Regex("[0-9]{10,13}")
    private val reSPX = Regex("[A-Z0-9]{14,20}")
    private val reGHN = Regex("[A-Z0-9]{6,9}")
    private val rePhone = Regex("[0-9]{4,12}")

    /** Kiểm tra mã/sđt và tự chọn hãng vận chuyển, giống bản gốc. Trả về lỗi nếu có. */
    suspend fun check(code: String, phone: String): TrackResult {
        val c = code.trim().uppercase()
        if (c.isEmpty()) return TrackResult("Vui lòng nhập mã vận đơn", "Transparent")
        return try {
            when {
                reJT.matches(c) -> {
                    if (phone.isBlank()) TrackResult("Vui lòng nhập số điện thoại", "Transparent")
                    else jt(c, phone.trim())
                }
                reSPX.matches(c) -> spx(c)
                reGHN.matches(c) -> {
                    if (phone.isBlank()) TrackResult("Vui lòng nhập số điện thoại", "Transparent")
                    else if (!rePhone.matches(phone.trim())) TrackResult("Mã vận đơn không hợp lệ", "Transparent")
                    else ghn(c, phone.trim())
                }
                else -> TrackResult("Mã vận đơn không hợp lệ", "Transparent")
            }
        } catch (e: Exception) {
            val hang = when { reJT.matches(c) -> "Lỗi ĐVVC J&T"; reSPX.matches(c) -> "Lỗi SPX"; else -> "Lỗi ĐVVC GHN" }
            TrackResult("$hang: ${e.message ?: ""}".trim(), "Transparent")
        }
    }

    private fun isError(t: String) = t.startsWith("Lỗi") || t.startsWith("Vui lòng") || t.startsWith("Mã vận đơn không hợp lệ")
    fun failed(r: TrackResult) = isError(r.text)

    private fun fmt(ms: Long) = SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()).format(Date(ms))

    private suspend fun http(url: String, method: String = "GET", body: String? = null,
                             headers: Map<String, String> = emptyMap()): String = withContext(Dispatchers.IO) {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.requestMethod = method
        conn.connectTimeout = 15000; conn.readTimeout = 15000
        headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
        if (body != null) { conn.doOutput = true; conn.outputStream.use { it.write(body.toByteArray()) } }
        val stream = if (conn.responseCode in 200..299) conn.inputStream else (conn.errorStream ?: conn.inputStream)
        stream.bufferedReader().use { it.readText() }
    }

    private suspend fun spx(code: String): TrackResult {
        val json = http("https://spx.vn/shipment/order/open/order/get_order_info?spx_tn=$code&language_code=vi",
            headers = mapOf("User-Agent" to UA, "Accept" to ACCEPT, "Accept-Language" to LANG))
        val records = JSONObject(json).optJSONObject("data")?.optJSONObject("sls_tracking_info")?.optJSONArray("records")
        if (records == null || records.length() == 0) return TrackResult("Chưa có thông tin", "Transparent")
        val r = records.getJSONObject(0)
        val text = fmt(r.optLong("actual_time") * 1000) + " : " + r.optString("buyer_description")
        return TrackResult(text, colorFor(text))
    }

    private suspend fun jt(code: String, phone: String): TrackResult {
        val html = http("https://jtexpress.vn/vi/tracking?type=track&billcode=$code&cellphone=$phone",
            headers = mapOf("User-Agent" to UA, "Accept" to ACCEPT, "Accept-Language" to LANG))
        val item = Jsoup.parse(html).select("div[class*=result-vandon-item]").firstOrNull()
            ?: return TrackResult("Chưa có thông tin", "Transparent")
        val time = item.select("ion-icon[name=time-outline] + span").firstOrNull()?.text().orEmpty()
        val date = item.select("ion-icon[name=calendar-clear-outline] + span").firstOrNull()?.text().orEmpty()
        val desc = item.children().getOrNull(1)?.text().orEmpty()
        val text = "$time $date : $desc".trim()
        val l = text.lowercase()
        val color = when {
            l.contains("đã ký nhận") -> "LightGreen"
            l.contains("hòan trả") || l.contains("hoàn trả") -> "MediumVioletRed"
            else -> "LightYellow"
        }
        return TrackResult(text, color)
    }

    private suspend fun ghn(code: String, phone: String): TrackResult {
        val body = JSONObject().put("order_code", code).put("phone_verify", phone).toString()
        val json = http("https://fe-online-gateway.ghn.vn/order-tracking/public-api/client/tracking-logs", "POST", body,
            mapOf("Content-Type" to "application/json", "Accept" to "application/json", "origin" to "https://donhang.ghn.vn",
                "referer" to "https://donhang.ghn.vn/", "priority" to "u=1, i", "User-Agent" to UA, "Accept-Language" to LANG))
        val logs = JSONObject(json).optJSONObject("data")?.optJSONArray("tracking_logs")
        if (logs == null || logs.length() == 0) return TrackResult("Chưa có thông tin", "Transparent")
        val l = logs.getJSONObject(0)
        val addr = l.optJSONObject("location")?.optString("address").orEmpty()
        val status = l.optString("status_name")
        val at = l.optString("action_at").replace("T", " ").take(16)
        val text = listOf(at, status, addr).filter { it.isNotBlank() }.joinToString(" : ")
        return TrackResult(text, colorFor(text))
    }

    private fun colorFor(text: String): String {
        val l = text.lowercase()
        return when {
            l.contains("giao hàng thành công") || l.contains("giao thành công") -> "LightGreen"
            l.contains("hủy") || l.contains("huỷ") || l.contains("hoàn trả") -> "LightPink"
            else -> "Transparent"
        }
    }
}
