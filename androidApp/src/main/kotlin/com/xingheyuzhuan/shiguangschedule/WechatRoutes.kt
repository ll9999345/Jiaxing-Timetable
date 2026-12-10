package com.xingheyuzhuan.shiguangschedule

import android.content.Context
import android.content.Intent
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.xingheyuzhuan.shiguangschedule.ui.campus.CardAction
import java.io.File
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.spec.MGF1ParameterSpec
import javax.crypto.Cipher
import javax.crypto.spec.*
import org.json.JSONObject

/** The device-issued launcher shortcuts stay sealed to this installation.
 * Only fixed WeChat actions are accepted. No URLs, target components or amounts are imported. */
internal object WechatRoutes {
    const val wx = "com.tencent.mm"
    const val mini = "com.tencent.mm.action.WX_SHORTCUT"
    const val biz = "com.tencent.mm.action.BIZSHORTCUT"
    private const val username = "LauncherUI.Shortcut.Username"
    private const val custom = "app_shortcut_custom_id"
    private const val from = "LauncherUI.From.Biz.Shortcut"
    private fun keys() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    // Preserve the original campus-card key and ciphertext exactly across upgrades.
    enum class Link(val alias: String, val filename: String, val folder: String, val suffix: String) {
        CARD("wechat-campus-launch-v1", "campus-wx.sealed", "campus-link", ""),
        WATER("wechat-water-launch-v1", "campus-water.sealed", "campus-water-link", ":water");

        fun saved(c: Context) = android.util.AtomicFile(File(c.noBackupFilesDir, filename))
        fun exchange(c: Context) = File(requireNotNull(c.getExternalFilesDir(null)), folder)
    }
    private val cached = mutableMapOf<Link, Map<CardAction, Intent>>()
    fun linked(c: Context, link: Link = Link.CARD) = link.saved(c).baseFile.isFile
    @Synchronized fun prepare(c: Context, link: Link) {
        val alias = link.alias
        val store = keys()
        if (!store.containsAlias(alias)) KeyPairGenerator.getInstance("RSA","AndroidKeyStore").apply {
            initialize(KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(2048).setDigests(KeyProperties.DIGEST_SHA256,KeyProperties.DIGEST_SHA1)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_RSA_OAEP).build())
            generateKeyPair()
        }
        val dir=link.exchange(c)
        dir.mkdirs()
        File(dir,"in.sealed").delete()
        File(dir,"public.der").writeBytes(keys().getCertificate(alias).publicKey.encoded)
    }
    private fun keysOf(x: JSONObject) = x.keys().asSequence().toSet()
    private fun field(x: JSONObject, k: String): String {
        val v = x.get(k)
        require(v is String && v.matches(Regex("[A-Za-z0-9_@.=-]{1,256}")))
        return v
    }
    private fun launch(action: String) = Intent(action).setPackage(wx)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)

    private fun miniIntent(a: JSONObject): Intent {
        require(keysOf(a) == setOf("id", "digest", "token", "type", "ext_info", "ext_info_1"))
        require(field(a, "type") == "1" && field(a, "ext_info_1") == "0")
        val intent = launch(mini).putExtra("type", 1).putExtra("ext_info_1", 0)
        for (k in listOf("id", "digest", "token", "ext_info")) intent.putExtra(k, field(a, k))
        return intent
    }

    fun parseWater(data: JSONObject): Intent {
        require(keysOf(data) == setOf("water"))
        return miniIntent(data.getJSONObject("water"))
    }

    fun parse(data: JSONObject): List<Intent> {
        require(keysOf(data) == setOf("mini", "biz"))
        val b = data.getJSONObject("biz")
        require(keysOf(b) == setOf(username, custom, from) && field(b, from) == "true")
        val topup = launch(biz).putExtra(from, true).putExtra(username, field(b, username))
            .putExtra(custom, field(b, custom))
        return listOf(miniIntent(data.getJSONObject("mini")), topup)
    }

    private fun decode(c: Context, link: Link, packet: ByteArray): Map<CardAction, Intent> {
        require(packet.size in 285..4096)
        val rsa=Cipher.getInstance("RSA/ECB/OAEPPadding")
        rsa.init(Cipher.DECRYPT_MODE,keys().getKey(link.alias,null),
            OAEPParameterSpec("SHA-256","MGF1",MGF1ParameterSpec.SHA1,PSource.PSpecified.DEFAULT))
        val key=rsa.doFinal(packet,0,256)
        return try {
            val aes=Cipher.getInstance("AES/GCM/NoPadding")
            aes.init(Cipher.DECRYPT_MODE,SecretKeySpec(key,"AES"),GCMParameterSpec(128,packet,256,12))
            aes.updateAAD((c.packageName + link.suffix).toByteArray())
            val bytes=aes.doFinal(packet,268,packet.size-268)
            try {
                val data = JSONObject(String(bytes, Charsets.UTF_8))
                when (link) {
                    Link.WATER -> mapOf(CardAction.WATER to parseWater(data))
                    Link.CARD -> parse(data).let { mapOf(CardAction.CODE to it[0], CardAction.RECHARGE to it[1]) }
                }
            } finally { bytes.fill(0) }
        } finally { key.fill(0) }
    }
    @Synchronized fun import(c: Context, link: Link) {
        val file=File(link.exchange(c),"in.sealed")
        require(file.length() in 285..4096)
        val bytes=file.readBytes()
        val decoded=decode(c,link,bytes)
        val target=link.saved(c)
        val out=target.startWrite()
        try { out.write(bytes); target.finishWrite(out) } catch(e:Exception){ target.failWrite(out); throw e }
        cached[link]=decoded
        file.delete()
        File(link.exchange(c),"public.der").delete()
    }
    @Synchronized fun forget(c: Context, link: Link) {
        cached.remove(link)
        link.saved(c).delete()
        keys().deleteEntry(link.alias)
        runCatching { for (name in listOf("in.sealed","public.der")) File(link.exchange(c),name).delete() }
    }
    @Synchronized fun intent(c: Context, action:CardAction):Intent {
        val link = when (action) {
            CardAction.CODE, CardAction.RECHARGE -> Link.CARD
            CardAction.WATER -> Link.WATER
        }
        val routes = cached.getOrPut(link) { decode(c, link, link.saved(c).readFully()) }
        return Intent(routes.getValue(action))
    }
}
