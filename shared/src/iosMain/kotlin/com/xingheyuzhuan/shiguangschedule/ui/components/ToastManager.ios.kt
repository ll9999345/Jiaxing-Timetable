package com.xingheyuzhuan.shiguangschedule.ui.components

/** iOS 先使用页面内提示；保留平台接口以便网页桥接不影响编译。 */
actual fun showPlatformToast(message: String) {
    // 暂不弹出阻塞式 UIAlertController，避免网页导入流程被打断。
}
