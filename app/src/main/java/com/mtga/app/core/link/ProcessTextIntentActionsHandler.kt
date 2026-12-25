package com.mtga.app.core.link

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo

/**
 * "Translate" on a text the app only shows: the text goes to Language, our translation app, by the way Android's own
 * selection menu hands a selected text to another app (ACTION_PROCESS_TEXT, read only). Only Language gets it: the
 * activity is looked for in Language's package alone, once its certificate is checked (OurReaders.installedPackage),
 * so another app under the same name never receives a word. Language missing: its page in Store opens. The app's
 * manifest names com.yaz.language in its queries (.debug in the debug one), else Android hides it.
 *
 * https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/core/java/android/widget/Editor.java#ProcessTextIntentActionsHandler
 * not ported: onInitializeMenu, performMenuItemAction, getLabel (platform: a TextView's own selection menu)
 * not ported: initializeAccessibilityActions, onInitializeAccessibilityNodeInfo, performAccessibilityAction (platform: a TextView's accessibility node)
 *
 * Shared across the apps of this base: edit Modules/shared, then run sync.
 */
class ProcessTextIntentActionsHandler(
    private val mContext: Context,
    private val reader: OurReaders.Reader = language,
    private val debug: Boolean = com.mtga.app.BuildConfig.DEBUG
) {
    private val mPackageManager: PackageManager = mContext.packageManager
    private val mSupportedActivities = mutableListOf<ResolveInfo>()
    private var storePage: Intent? = null

    init {
        loadSupportedActivities()
        if (mSupportedActivities.isEmpty()) storePage = OurReaders.storePage(mContext, reader.packageName)
    }

    /** Whether a tap leads somewhere: Language is there and ours, or Store can show its page. */
    val canProcessText: Boolean get() = mSupportedActivities.isNotEmpty() || storePage != null

    /** The activity of Language opens on [selectedText], or its page in Store when it is missing. False when neither opened. */
    fun performAction(selectedText: String): Boolean {
        val resolveInfo = mSupportedActivities.firstOrNull()
            ?: return runCatching { mContext.startActivity(storePage ?: return false) }.isSuccess
        return fireIntent(createProcessTextIntentForResolveInfo(resolveInfo), selectedText)
    }

    // The platform waits for a result to put back in an editable field. A read only text takes none, so a plain start.
    private fun fireIntent(intent: Intent, text: String): Boolean {
        if (Intent.ACTION_PROCESS_TEXT != intent.action) return false
        val selectedText = trimToSize(text, PROCESS_TEXT_LENGTH)
        intent.putExtra(Intent.EXTRA_PROCESS_TEXT, selectedText)
        return runCatching { mContext.startActivity(intent) }.isSuccess
    }

    private fun loadSupportedActivities() {
        mSupportedActivities.clear()
        val packageName = OurReaders.installedPackage(mContext, reader, debug) ?: return
        val unfiltered = mPackageManager.queryIntentActivities(createProcessTextIntent().setPackage(packageName), 0)
        for (info in unfiltered) {
            if (isSupportedActivity(info)) mSupportedActivities.add(info)
        }
    }

    private fun isSupportedActivity(info: ResolveInfo): Boolean =
        info.activityInfo.exported &&
            (info.activityInfo.permission == null ||
                mContext.checkSelfPermission(info.activityInfo.permission) == PackageManager.PERMISSION_GRANTED)

    private fun createProcessTextIntentForResolveInfo(info: ResolveInfo): Intent =
        createProcessTextIntent()
            .putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true)
            .setClassName(info.activityInfo.packageName, info.activityInfo.name)

    private fun createProcessTextIntent(): Intent =
        Intent()
            .setAction(Intent.ACTION_PROCESS_TEXT)
            .setType("text/plain")

    companion object {
        /** Language, its release certificate as Store pins it. */
        val language = OurReaders.Reader(
            "Language", "com.yaz.language", emptySet(), "F006B86DADC9BE1C68DEAB3F53500DC04F7CB03A69D5BBD79DAA0CAD8160431B"
        )

        /** Half of the platform's PARCEL_SAFE_TEXT_LENGTH, far over any post. */
        internal const val PROCESS_TEXT_LENGTH = 50_000

        // https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/core/java/android/text/TextUtils.java#trimToSize
        internal fun trimToSize(text: String, length: Int): String {
            var size = length
            if (text.length <= size) return text
            if (Character.isHighSurrogate(text[size - 1]) && Character.isLowSurrogate(text[size])) size -= 1
            return text.substring(0, size)
        }
    }
}
