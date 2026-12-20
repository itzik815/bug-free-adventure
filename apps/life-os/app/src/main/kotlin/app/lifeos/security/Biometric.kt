package app.lifeos.security

import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

object Biometric {
    private const val AUTH = BIOMETRIC_WEAK or DEVICE_CREDENTIAL

    /** True when the phone has a fingerprint/face or a screen lock that can protect the app. */
    fun available(activity: FragmentActivity): Boolean =
        BiometricManager.from(activity).canAuthenticate(AUTH) == BiometricManager.BIOMETRIC_SUCCESS

    fun prompt(activity: FragmentActivity, onFail: (() -> Unit)? = null, onSuccess: () -> Unit) {
        if (!available(activity)) { onSuccess(); return } // lock removed from the phone: don't lock the user out
        val prompt = BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onSuccess()
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) { onFail?.invoke() }
        })
        prompt.authenticate(
            BiometricPrompt.PromptInfo.Builder()
                .setTitle("פתיחת LIFE OS")
                .setSubtitle("המידע שלך מוגן")
                .setAllowedAuthenticators(AUTH)
                .build(),
        )
    }
}
