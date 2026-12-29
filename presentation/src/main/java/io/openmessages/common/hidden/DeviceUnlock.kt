/*
 * Copyright (C) 2026 OpenMessages contributors
 *
 * This file is part of Open Messages.
 *
 * Open Messages is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * Open Messages is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with Open Messages.  If not, see <http://www.gnu.org/licenses/>.
 */
package io.openmessages.common.hidden

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_WEAK
import android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import androidx.annotation.RequiresApi
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.getSystemService
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.withResumed
import io.openmessages.R
import io.openmessages.util.note
import kotlinx.coroutines.launch

/** Whether the phone has a screen lock to ask for */
val Context.hasScreenLock: Boolean get() = getSystemService<KeyguardManager>()?.isDeviceSecure == true

/**
 * Asks for the phone's own lock, a fingerprint, a face, a code or a pattern, and tells [onResult]
 * whether it was given. A phone without a lock lets anyone through.
 */
class DeviceUnlock(private val activity: AppCompatActivity, private val onResult: (Boolean) -> Unit) {

    private val lockScreen = activity.registerForActivityResult(StartActivityForResult()) { result ->
        note { "screen lock closed with result ${result.resultCode}, -1 when passed" }
        onResult(result.resultCode == Activity.RESULT_OK)
    }

    fun ask() {
        // A screen still opening would be refused the prompt
        activity.lifecycleScope.launch { activity.withResumed(::askNow) }
    }

    private fun askNow() = when {
        !activity.hasScreenLock -> {
            note { "no screen lock on the phone, let through" }
            onResult(true)
        }
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> {
            note { "screen lock asked, by the biometric prompt" }
            showPrompt()
        }
        else -> {
            note { "screen lock asked, by the lock screen" }
            showLockScreen()
        }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun showPrompt() = BiometricPrompt.Builder(activity)
        .setTitle(activity.getString(R.string.hidden_unlock))
        .setAllowedAuthenticators(BIOMETRIC_WEAK or DEVICE_CREDENTIAL)
        .setConfirmationRequired(false)
        .build()
        .authenticate(CancellationSignal(), activity.mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                note { "screen lock passed" }
                onResult(true)
            }

            override fun onAuthenticationError(errorCode: Int, message: CharSequence) {
                note { "screen lock refused or cancelled, error $errorCode" }
                onResult(false)
            }
        })

    /** The only way to accept the code as well as a fingerprint before Android 11 */
    @Suppress("DEPRECATION")
    private fun showLockScreen() {
        val intent = activity.getSystemService<KeyguardManager>()
            ?.createConfirmDeviceCredentialIntent(activity.getString(R.string.hidden_unlock), null)
        if (intent == null) {
            note { "the phone gave no lock screen to show, refused" }
            onResult(false)
        } else {
            lockScreen.launch(intent)
        }
    }
}
