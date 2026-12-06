package com.companyname.shopee_checkdon

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Một dòng đơn hàng (giống model của bản gốc: MaVanDon, SoDienThoai, TinhTrangDonHang, GhiChu, GiaTien, MauNen). */
data class Order(
    val maVanDon: String,
    val soDienThoai: String = "",
    val tinhTrangDonHang: String = "",
    val ghiChu: String = "",
    val giaTien: String = "",
    val mauNen: String = "Transparent",
)

/** Lưu/đọc danh sách vào dulieu_donhang.json và delay vào SharedPreferences("DelayTime"). */
class Store(private val dir: File, private val prefs: android.content.SharedPreferences) {
    private val file get() = File(dir, "dulieu_donhang.json")

    fun load(): List<Order> = try {
        if (!file.exists()) emptyList() else {
            val arr = JSONArray(file.readText())
            (0 until arr.length()).map {
                val o = arr.getJSONObject(it)
                Order(
                    o.optString("MaVanDon"), o.optString("SoDienThoai"),
                    o.optString("TinhTrangDonHang"), o.optString("GhiChu"),
                    o.optString("GiaTien"), o.optString("MauNen", "Transparent"),
                )
            }
        }
    } catch (e: Exception) { emptyList() }

    fun save(list: List<Order>) {
        val arr = JSONArray()
        list.forEach {
            arr.put(JSONObject().put("MaVanDon", it.maVanDon).put("SoDienThoai", it.soDienThoai)
                .put("TinhTrangDonHang", it.tinhTrangDonHang).put("GhiChu", it.ghiChu)
                .put("GiaTien", it.giaTien).put("MauNen", it.mauNen))
        }
        file.writeText(arr.toString())
    }

    var delayMs: Int
        get() = prefs.getInt("DelayTime", 1500)
        set(v) { prefs.edit().putInt("DelayTime", v).apply() }
}
