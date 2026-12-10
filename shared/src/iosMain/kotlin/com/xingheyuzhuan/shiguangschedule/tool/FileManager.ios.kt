package com.xingheyuzhuan.shiguangschedule.tool

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.toComposeImageBitmap
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.cValue
import kotlinx.cinterop.usePinned
import org.jetbrains.skia.Image
import platform.Foundation.NSData
import platform.Foundation.NSMutableData
import platform.Foundation.NSURL
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.appendBytes
import platform.Foundation.initWithBytes
import platform.UIKit.UIApplication
import platform.UIKit.UIImage
import platform.UIKit.UIImageJPEGRepresentation
import platform.UIKit.UIImagePickerController
import platform.UIKit.UIImagePickerControllerDelegateProtocol
import platform.UIKit.UIImagePickerControllerOriginalImage
import platform.UIKit.UIImagePickerControllerSourceType
import platform.UIKit.UINavigationControllerDelegateProtocol
import platform.UIKit.UIDocumentPickerDelegateProtocol
import platform.UIKit.UIDocumentPickerViewController
import platform.UIKit.UIViewController
import platform.UIKit.UIView
import platform.UIKit.UIWindow
import platform.UIKit.UIWindowScene
import platform.CoreGraphics.CGRect
import platform.posix.memcpy

@OptIn(ExperimentalForeignApi::class)
private class IosFileManager(
    private var callbacks: FileManagerCallbacks
) : FileManager {
    private var imagePickerDelegate: ImagePickerDelegate? = null
    private var documentPickerDelegate: DocumentPickerDelegate? = null

    fun updateCallbacks(value: FileManagerCallbacks) {
        callbacks = value
    }

    override fun pickImage() {
        val presenter = topViewController()
        if (presenter == null) {
            callbacks.onImagePicked?.invoke(null)
            return
        }
        val picker = UIImagePickerController().apply {
            sourceType = UIImagePickerControllerSourceType.UIImagePickerControllerSourceTypePhotoLibrary
        }
        imagePickerDelegate = ImagePickerDelegate(
            onPicked = { image ->
                callbacks.onImagePicked?.invoke(image?.toImageBitmap())
            },
            onFinished = { picker.dismissViewControllerAnimated(true, completion = null) }
        )
        picker.delegate = imagePickerDelegate
        presenter.presentViewController(picker, animated = true, completion = null)
    }

    override fun importFile(allowedExtensions: List<String>) {
        val presenter = topViewController()
        if (presenter == null) {
            callbacks.onFileImported?.invoke(null, null)
            return
        }
        val picker = UIDocumentPickerViewController(
            forOpeningContentTypes = listOf(platform.UniformTypeIdentifiers.UTTypeData),
            asCopy = true
        )
        documentPickerDelegate = DocumentPickerDelegate(
            onPicked = { url ->
                val data = platform.Foundation.NSFileManager.defaultManager.contentsAtPath(url.path ?: "")
                callbacks.onFileImported?.invoke(data?.toByteArray(), url.lastPathComponent)
            },
            onCancelled = { callbacks.onFileImported?.invoke(null, null) },
            onFinished = { picker.dismissViewControllerAnimated(true, completion = null) }
        )
        picker.delegate = documentPickerDelegate
        presenter.presentViewController(picker, animated = true, completion = null)
    }

    override fun exportFile(defaultFileName: String, bytes: ByteArray) {
        val presenter = topViewController()
        if (presenter == null) {
            callbacks.onFileExported?.invoke(false)
            return
        }
        val path = NSTemporaryDirectory().trimEnd('/') + "/" + defaultFileName
        val url = NSURL.fileURLWithPath(path)
        val writeSucceeded = platform.Foundation.NSFileManager.defaultManager.createFileAtPath(
            path,
            contents = bytes.toNSData(),
            attributes = null
        )
        if (!writeSucceeded) {
            callbacks.onFileExported?.invoke(false)
            return
        }

        val picker = UIDocumentPickerViewController(
            forExportingURLs = listOf(url),
            asCopy = true
        )
        documentPickerDelegate = DocumentPickerDelegate(
            onPicked = { callbacks.onFileExported?.invoke(true) },
            onCancelled = { callbacks.onFileExported?.invoke(false) },
            onFinished = { picker.dismissViewControllerAnimated(true, completion = null) }
        )
        picker.delegate = documentPickerDelegate
        presenter.presentViewController(picker, animated = true, completion = null)
    }
}

@Composable
actual fun rememberFileManager(callbacks: FileManagerCallbacks): FileManager {
    return remember { IosFileManager(callbacks) }.also { it.updateCallbacks(callbacks) }
}

@OptIn(ExperimentalForeignApi::class)
private class ImagePickerDelegate(
    private val onPicked: (UIImage?) -> Unit,
    private val onFinished: () -> Unit
) : UIView(frame = cValue<CGRect> {
    origin.x = 0.0
    origin.y = 0.0
    size.width = 0.0
    size.height = 0.0
}),
    UIImagePickerControllerDelegateProtocol,
    UINavigationControllerDelegateProtocol {
    override fun imagePickerController(
        picker: UIImagePickerController,
        didFinishPickingMediaWithInfo: Map<Any?, *>
    ) {
        onPicked(didFinishPickingMediaWithInfo[UIImagePickerControllerOriginalImage] as? UIImage)
        onFinished()
    }

    override fun imagePickerControllerDidCancel(picker: UIImagePickerController) {
        onPicked(null)
        onFinished()
    }
}

@OptIn(ExperimentalForeignApi::class)
private class DocumentPickerDelegate(
    private val onPicked: (NSURL) -> Unit,
    private val onCancelled: () -> Unit,
    private val onFinished: () -> Unit
) : UIView(frame = cValue<CGRect> {
    origin.x = 0.0
    origin.y = 0.0
    size.width = 0.0
    size.height = 0.0
}), UIDocumentPickerDelegateProtocol {

    override fun documentPicker(
        controller: UIDocumentPickerViewController,
        didPickDocumentsAtURLs: List<*>
    ) {
        (didPickDocumentsAtURLs.firstOrNull() as? NSURL)?.let(onPicked)
        onFinished()
    }

    override fun documentPickerWasCancelled(controller: UIDocumentPickerViewController) {
        onCancelled()
        onFinished()
    }
}

@OptIn(ExperimentalForeignApi::class)
private fun topViewController(controller: UIViewController? = null): UIViewController? {
    val windowScene = UIApplication.sharedApplication.connectedScenes
        .firstOrNull { it is UIWindowScene } as? UIWindowScene
    val root = windowScene?.windows
        .orEmpty()
        .map { it as? UIWindow }
        .firstOrNull { it?.isKeyWindow() == true }
        ?.rootViewController
    val base = controller ?: root
    val presented = base?.presentedViewController
    return if (presented != null) topViewController(presented) else base
}

@OptIn(ExperimentalForeignApi::class)
@Suppress("DEPRECATION_ERROR")
private fun ByteArray.toNSData(): NSData {
    if (isEmpty()) return NSData()
    return usePinned { pinned ->
        NSData().initWithBytes(pinned.addressOf(0), size.toULong())
    }
}

@OptIn(ExperimentalForeignApi::class)
private fun NSData.toByteArray(): ByteArray {
    val length = length.toInt()
    if (length <= 0) return ByteArray(0)
    return ByteArray(length).also { result ->
        result.usePinned { pinned ->
            memcpy(pinned.addressOf(0), bytes, length.toULong())
        }
    }
}

@OptIn(ExperimentalForeignApi::class)
private fun UIImage.toImageBitmap() =
    UIImageJPEGRepresentation(this, 0.95)?.toByteArray()?.let { Image.makeFromEncoded(it).toComposeImageBitmap() }
