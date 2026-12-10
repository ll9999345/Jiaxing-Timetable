package com.xingheyuzhuan.shiguangschedule

import android.app.Activity
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.webkit.CookieManager
import android.widget.TextView
import cn.local.jxda.assistant.SecretStore
import cn.local.zfjw.schedule.*
import org.json.JSONObject
import java.io.File
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.spec.MGF1ParameterSpec
import javax.crypto.Cipher
import javax.crypto.spec.*

// Only the private app sandbox can request provisioning. No activity extras, public files,
// network listener or account export. The transport key is destroyed after the read-back.
internal object PrivateMove {
    private const val alias = "campus-once"
    fun handle(activity: Activity): Boolean {
        val dir=activity.noBackupFilesDir
        if(!File(dir,"moving").isFile)return false
        val label=TextView(activity).apply { setText(com.xingheyuzhuan.shiguangschedule.R.string.campus_moving);textSize=18f;setPadding(64,200,64,64) }
        activity.setContentView(label)
        val state=File(dir,"move-status")
        try {
            val keys=KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            val packet=File(dir,"sealed")
            if(!packet.exists()){
                check(!File(dir,"moved").exists())
                if(!keys.containsAlias(alias))KeyPairGenerator.getInstance("RSA","AndroidKeyStore").apply {
                    initialize(KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_DECRYPT)
                        .setKeySize(2048).setDigests(KeyProperties.DIGEST_SHA256,KeyProperties.DIGEST_SHA1)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_RSA_OAEP).build())
                    generateKeyPair()
                }
                File(dir,"recipient.der").writeBytes(keys.getCertificate(alias).publicKey.encoded)
                state.writeText("ready")
                return true
            }
            check(packet.length() in 285..16384)
            val bytes=packet.readBytes()
            val unwrap=Cipher.getInstance("RSA/ECB/OAEPPadding")
            unwrap.init(Cipher.DECRYPT_MODE,keys.getKey(alias,null),OAEPParameterSpec("SHA-256","MGF1",MGF1ParameterSpec.SHA1,PSource.PSpecified.DEFAULT))
            val key=unwrap.doFinal(bytes,0,256)
            val cipher=Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE,SecretKeySpec(key,"AES"),GCMParameterSpec(128,bytes,256,12))
            cipher.updateAAD(activity.packageName.toByteArray())
            val data=JSONObject(String(cipher.doFinal(bytes,268,bytes.size-268),Charsets.UTF_8))
            key.fill(0)
            val p=activity.getSharedPreferences("zfjw",0)
            val e=activity.getSharedPreferences("erke_local",0)
            check(!e.getBoolean("auto_revive",false))
            check(e.getString("cas_user","")==data.getString("casUser"))
            val cas=data.getString("casPassword")
            check(cas.isNotBlank() && SecretStore.save(activity,cas) && SecretStore.load(activity)==cas)
            SchoolAccount.save(activity,data.getString("casUser"),cas)
            check(SchoolAccount.load(activity).getString("password")==cas && SchoolAccount.load(activity).getString("user")==data.getString("casUser"))
            AcademicAccount.save(activity,data.getString("user"),data.getString("academicPassword"))
            check(AcademicAccount.load(activity).getString("password")==data.getString("academicPassword") && AcademicAccount.load(activity).getString("user")==data.getString("user"))
            Api.saveToken(p,data.getString("token"))
            check(Api.token(p)==data.getString("token"))
            if(data.getBoolean("wasManaged"))p.persistChecked { putString("move_pending_connection",CampusScheduleSync.connectionStamp(p)) }
            // The school cookie with the most specific path is sent first by WebView.
            // Restore it only for the official HTTPS school path. Never seed shared CAS domains.
            val first=e.getString("session_cookie","").orEmpty().split(';').map{it.trim()}.firstOrNull{it.matches(Regex("SESSION=[A-Za-z0-9_+=%./-]+"))}
            if(first!=null)CookieManager.getInstance().apply {
                setCookie("https://twdekt.zjxu.edu.cn/dekt/",first+"; Path=/dekt; Secure; HttpOnly")
                flush()
            }
            keys.deleteEntry(alias)
            check(packet.delete())
            File(dir,"recipient.der").delete()
            File(dir,"moved").writeText("1")
            state.writeText("verified")
            label.text="本机加密保存已核对，正在检查迁移记录。"
        } catch (error:Exception) {
            state.writeText("failed-"+error.javaClass.simpleName)
            label.text="迁移尚未完成。请保留两个原应用，原记录未删除。"
        }
        return true
    }
}
