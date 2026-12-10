package com.xingheyuzhuan.shiguangschedule.tool

import org.koin.core.annotation.Single

/**
 * iOS 加密适配的占位实现。
 * 在引入 Keychain/CommonCrypto 前不保存任何明文秘密，也不伪造加密成功。
 */
@Single
actual class SecureCrypto {
    actual fun encrypt(data: String): CryptoResult? = null

    actual fun decrypt(encryptedData: String, ivString: String): String? = null
}
