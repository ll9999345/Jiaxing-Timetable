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

/** The two device-issued launcher shortcuts stay sealed to this installation.
 * Only fixed WeChat actions are accepted. No URLs, target components or amounts are imported. */
internal object WechatRoutes {
    const val wx = "com.tencent.mm"
    const val mini = "com.tencent.mm.action.WX_SHORTCUT"
    const val biz = "com.tencent.mm.action.BIZSHORTCUT"
    private const val alias = "wechat-campus-launch-v1"
    private const val username = "LauncherUI.Shortcut.Username"
    private const val custom = "app_shortcut_custom_id"
    private const val from = "LauncherUI.From.Biz.Shortcut"
    private fun keys() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    private fun saved(c: Context) = File(c.noBackupFilesDir, "campus-wx.sealed")
    private fun exchange(c: Context) = File(requireNotNull(c.getExternalFilesDir(null)), "campus-link")
    @Volatile private var cached: List<Intent>? = null
    fun linked(c: Context) = saved(c).isFile
    @Synchronized fun prepare(c: Context) {
        val store = keys()
        if (!store.containsAlias(alias)) KeyPairGenerator.getInstance("RSA","AndroidKeyStore").apply {
            initialize(KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(2048).setDigests(KeyProperties.DIGEST_SHA256,KeyProperties.DIGEST_SHA1)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_RSA_OAEP).build())
            generateKeyPair()
        }
        val dir=exchange(c)
        dir.mkdirs()
        File(dir,"in.sealed").delete()
        File(dir,"public.der").writeBytes(keys().getCertificate(alias).publicKey.encoded)
    }
    fun parse(data: JSONObject): List<Intent> {
        val a=data.getJSONObject("mini")
        val b=data.getJSONObject("biz")
        require(data.length()==2 && a.keys().asSequence().toSet()==setOf("id","digest","token","type","ext_info","ext_info_1"))
        require(b.keys().asSequence().toSet()==setOf(username,custom,from))
        fun field(x: JSONObject,k:String):String = x.getString(k).also { require(it.matches(Regex("[A-Za-z0-9_@.=-]{1,256}"))) }
        require(field(a,"type")=="1" && field(a,"ext_info_1")=="0" && field(b,from)=="true")
        fun launch(action:String) = Intent(action).setPackage(wx)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val code=launch(mini).putExtra("type",1).putExtra("ext_info_1",0)
        for(k in listOf("id","digest","token","ext_info")) code.putExtra(k,field(a,k))
        val topup=launch(biz).putExtra(from,true).putExtra(username,field(b,username)).putExtra(custom,field(b,custom))
        return listOf(code,topup)
    }
    private fun decode(c: Context, packet:ByteArray):List<Intent>{
        require(packet.size in 285..4096)
        val rsa=Cipher.getInstance("RSA/ECB/OAEPPadding")
        rsa.init(Cipher.DECRYPT_MODE,keys().getKey(alias,null),
            OAEPParameterSpec("SHA-256","MGF1",MGF1ParameterSpec.SHA1,PSource.PSpecified.DEFAULT))
        val key=rsa.doFinal(packet,0,256)
        return try {
            val aes=Cipher.getInstance("AES/GCM/NoPadding")
            aes.init(Cipher.DECRYPT_MODE,SecretKeySpec(key,"AES"),GCMParameterSpec(128,packet,256,12))
            aes.updateAAD(c.packageName.toByteArray())
            val bytes=aes.doFinal(packet,268,packet.size-268)
            try { parse(JSONObject(String(bytes,Charsets.UTF_8))) } finally { bytes.fill(0) }
        } finally { key.fill(0) }
    }
    @Synchronized fun import(c: Context) {
        val file=File(exchange(c),"in.sealed")
        require(file.length() in 285..4096)
        val bytes=file.readBytes()
        val decoded=decode(c,bytes)
        val target=android.util.AtomicFile(saved(c))
        val out=target.startWrite()
        try { out.write(bytes); target.finishWrite(out) } catch(e:Exception){ target.failWrite(out); throw e }
        cached=decoded
        file.delete()
        File(exchange(c),"public.der").delete()
    }
    @Synchronized fun forget(c: Context) {
        cached=null
        android.util.AtomicFile(saved(c)).delete()
        keys().deleteEntry(alias)
        runCatching { for (name in listOf("in.sealed","public.der")) File(exchange(c),name).delete() }
    }
    @Synchronized fun intent(c: Context, action:CardAction):Intent {
        val routes=cached ?: decode(c,android.util.AtomicFile(saved(c)).readFully()).also { cached=it }
        return Intent(routes[if(action==CardAction.CODE) 0 else 1])
    }
}
