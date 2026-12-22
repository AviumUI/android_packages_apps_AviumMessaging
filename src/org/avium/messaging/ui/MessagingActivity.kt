package org.avium.messaging.ui

import android.Manifest
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.provider.Telephony
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModelProvider
import org.avium.messaging.R
import org.avium.messaging.data.MessagingRepository
import org.avium.messaging.notification.ActiveChatTracker
import org.avium.messaging.ui.theme.AviumMessagingTheme

class MessagingActivity : ComponentActivity() {

    private lateinit var viewModel: MessagingViewModel

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        viewModel.refreshPermissionsAndStatus()
    }

    private val defaultSmsRoleLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) {
        viewModel.refreshPermissionsAndStatus()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        viewModel = ViewModelProvider(
            this,
            ViewModelProvider.AndroidViewModelFactory.getInstance(application),
        )[MessagingViewModel::class.java]

        if (savedInstanceState == null) {
            viewModel.handleIncomingIntent(intent)
        }

        setContent {
            AviumMessagingTheme {
                MessagingScreens(
                    viewModel = viewModel,
                    onCallNumber = ::dialNumber,
                    onRequestDefaultSms = ::requestDefaultSmsRole,
                    onRequestPermissions = ::requestCorePermissions,
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        ActiveChatTracker.isAppForeground = true
        viewModel.refreshPermissionsAndStatus()
    }

    override fun onPause() {
        ActiveChatTracker.isAppForeground = false
        super.onPause()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        viewModel.handleIncomingIntent(intent)
    }

    private fun dialNumber(phoneNumber: String) {
        val clean = phoneNumber.trim()
        if (clean.isEmpty()) return
        val dialIntent = Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", clean, null))
        runCatching { startActivity(dialIntent) }
    }

    private fun requestDefaultSmsRole() {
        val roleManager = getSystemService(RoleManager::class.java)
        if (roleManager != null && roleManager.isRoleAvailable(RoleManager.ROLE_SMS) &&
            !roleManager.isRoleHeld(RoleManager.ROLE_SMS)
        ) {
            val launched = runCatching {
                defaultSmsRoleLauncher.launch(roleManager.createRequestRoleIntent(RoleManager.ROLE_SMS))
            }.isSuccess
            if (launched) return
        }
        runCatching {
            val fallbackIntent = Intent(Telephony.Sms.Intents.ACTION_CHANGE_DEFAULT).apply {
                putExtra(Telephony.Sms.Intents.EXTRA_PACKAGE_NAME, packageName)
            }
            defaultSmsRoleLauncher.launch(fallbackIntent)
        }
    }

    private fun requestCorePermissions() {
        val requiredPermissions = arrayOf(
            Manifest.permission.READ_SMS,
            Manifest.permission.RECEIVE_SMS,
            Manifest.permission.SEND_SMS,
            Manifest.permission.RECEIVE_MMS,
            Manifest.permission.RECEIVE_WAP_PUSH,
            Manifest.permission.READ_CONTACTS,
            Manifest.permission.READ_PHONE_STATE,
            Manifest.permission.READ_PHONE_NUMBERS,
            Manifest.permission.POST_NOTIFICATIONS,
        )
        val missing = requiredPermissions.filter { perm ->
            ContextCompat.checkSelfPermission(this, perm) != PackageManager.PERMISSION_GRANTED
        }
        val prefs = getSharedPreferences(MessagingRepository.PREFS_NAME, Context.MODE_PRIVATE)
        val askedBefore = prefs.getBoolean("has_requested_permissions", false)
        val permanentlyDenied = missing.isNotEmpty() && askedBefore && missing.all { perm ->
            !shouldShowRequestPermissionRationale(perm)
        }
        if (permanentlyDenied) {
            Toast.makeText(
                this,
                getString(R.string.permission_permanently_denied_toast),
                Toast.LENGTH_LONG,
            ).show()
            runCatching {
                val settingsIntent = Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", packageName, null),
                )
                startActivity(settingsIntent)
            }
            return
        }
        prefs.edit().putBoolean("has_requested_permissions", true).apply()
        permissionLauncher.launch(requiredPermissions)
    }
}
