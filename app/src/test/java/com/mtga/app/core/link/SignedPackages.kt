package com.mtga.app.core.link

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.content.pm.SigningInfo
import java.security.MessageDigest
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowApplicationPackageManager

/**
 * Packages installed with a signer for the tests of Language's door, Frontr's own helper:
 * https://raw.githubusercontent.com/213YaZ786/Frontr/main/app/src/test/java/com/frontr/app/core/link/SignedPackages.kt#SignedPackages
 * on Robolectric's package manager (ShadowPackageManager.installPackage) given a PackageInfo whose SigningInfo holds the
 * signer (ShadowSigningInfo.setSignatures), as Robolectric's own tests of signatures build them
 * https://github.com/robolectric/robolectric/blob/master/robolectric/src/test/java/org/robolectric/shadows/ShadowPackageManagerTest.java
 */
object SignedPackages {

    /** A signer of ours for the tests, and another one. Any bytes make a Signature; only their digest is compared. */
    val OURS = Signature(byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8))
    val OTHER = Signature(byteArrayOf(9, 9, 9, 9))

    /** The SHA-256 of [signature] in upper case hex, the form of OurReaders' table. */
    fun digest(signature: Signature): String =
        MessageDigest.getInstance("SHA-256").digest(signature.toByteArray()).joinToString("") { "%02X".format(it) }

    /** Installs [packageName] signed by [signers]. */
    fun install(packageName: String, vararg signers: Signature) {
        val signingInfo = Shadow.newInstanceOf(SigningInfo::class.java)
        shadowOf(signingInfo).setSignatures(arrayOf(*signers))
        val info = PackageInfo().apply {
            this.packageName = packageName
            this.signingInfo = signingInfo
            @Suppress("DEPRECATION")
            signatures = arrayOf(*signers)
            applicationInfo = ApplicationInfo().apply { this.packageName = packageName }
        }
        shadowOf(RuntimeEnvironment.getApplication().packageManager).installPackage(info)
    }

    /** Signs the app running the test with [signer], so a debug sister signed alike matches (checkSignatures). */
    fun signThisApp(context: Context, signer: Signature) {
        val signingInfo = Shadow.newInstanceOf(SigningInfo::class.java)
        shadowOf(signingInfo).setSignatures(arrayOf(signer))
        shadowOf(context.packageManager).getInternalMutablePackageInfo(context.packageName).apply {
            this.signingInfo = signingInfo
            @Suppress("DEPRECATION")
            signatures = arrayOf(signer)
        }
    }

    /** Grants this app the door of Store's [storePackage], as Android does once both are installed. */
    fun grantDoor(storePackage: String) {
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions("$storePackage.permission.DOOR")
    }

    /**
     * Gives [packageName] an activity for the selected text, as an app's manifest declares one:
     * https://developer.android.com/reference/android/content/Intent#ACTION_PROCESS_TEXT
     */
    fun addProcessText(packageName: String, exported: Boolean = true, permission: String? = null): ComponentName {
        val component = ComponentName(packageName, "$packageName.ProcessTextActivity")
        val shadow = shadowOf(RuntimeEnvironment.getApplication().packageManager)
        shadow.addOrUpdateActivity(
            ActivityInfo().apply {
                this.packageName = packageName
                name = component.className
                this.exported = exported
                this.permission = permission
                applicationInfo = ApplicationInfo().apply { this.packageName = packageName }
            }
        )
        shadow.addIntentFilterForActivity(
            component,
            IntentFilter(Intent.ACTION_PROCESS_TEXT).apply {
                addCategory(Intent.CATEGORY_DEFAULT)
                addDataType("text/plain")
            }
        )
        return component
    }
}

/**
 * PackageManager.hasSigningCertificate, which Robolectric leaves to a package service it does not have (the call fails):
 * whether the package's signers hold [certificate], as raw X.509 bytes or their SHA-256, the platform's
 * SigningDetails.hasCertificate
 * https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/core/java/android/content/pm/SigningDetails.java
 * on Robolectric's installed packages. Given to the tests through @Config(shadows), as Robolectric's custom shadows are.
 */
@Implements(className = "android.app.ApplicationPackageManager", isInAndroidSdk = false)
class SigningPackageManager : ShadowApplicationPackageManager() {

    @Implementation
    protected fun hasSigningCertificate(packageName: String, certificate: ByteArray, type: Int): Boolean {
        val info = runCatching {
            RuntimeEnvironment.getApplication().packageManager.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        }.getOrNull() ?: return false
        val signers = info.signingInfo?.apkContentsSigners ?: return false
        return signers.any { signer ->
            when (type) {
                PackageManager.CERT_INPUT_SHA256 -> MessageDigest.getInstance("SHA-256").digest(signer.toByteArray()).contentEquals(certificate)
                PackageManager.CERT_INPUT_RAW_X509 -> signer.toByteArray().contentEquals(certificate)
                else -> false
            }
        }
    }
}
