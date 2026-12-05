package com.example.securedb

import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import java.io.File
import java.util.concurrent.Executor

class LoginActivity : BaseActivity() {

    companion object {
        private const val AUTH_PREFS = "secure_vault_auth"
        private const val KEY_SAVED_PASS = "saved_pass"
        private const val KEY_FAILED_ATTEMPTS = "failed_attempts"
        private const val MAX_ATTEMPTS = 5
        private const val DATABASE_NAME = "secure_vault.db"
    }

    private var secretClickCount = 0
    private var volumeSequence = ""
    private lateinit var executor: Executor
    private lateinit var biometricPrompt: BiometricPrompt
    private lateinit var promptInfo: BiometricPrompt.PromptInfo

    private val authPrefs by lazy { getSharedPreferences(AUTH_PREFS, MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        System.loadLibrary("sqlcipher")

        // The vault is being opened again, so consume any pending auto-lock request.
        // Otherwise unlocking would immediately bounce back to this screen.
        VaultApplication.shouldLock = false

        if (!databaseExists()) {
            startActivity(Intent(this, SetupActivity::class.java))
            finish()
            return
        }

        setContentView(R.layout.activity_login)

        val animationView = findViewById<AnimationView>(R.id.loginAnimationView)
        animationView.setAnimation(ThemeManager.getAnimation(this))

        val bgImage = findViewById<ImageView>(R.id.loginBgImage)
        ThemeManager.applyBackground(bgImage)

        val passInput = findViewById<EditText>(R.id.loginPassInput)
        val btnLogin = findViewById<Button>(R.id.btnLogin)
        val titleText = findViewById<TextView>(R.id.loginTitle)
        val secretWipe = findViewById<TextView>(R.id.versionLabel)

        ThemeManager.applyThemeToEditText(passInput)
        ThemeManager.applyThemeToButton(btnLogin)
        ThemeManager.applyFontToView(titleText)
        ThemeManager.applyFontToView(secretWipe) // Keep it subtle but themed

        btnLogin.setOnClickListener {
            val password = passInput.text.toString()
            if (password.isNotEmpty()) {
                val passBytes = password.toByteArray()
                if (validatePassword(passBytes)) {
                    savePasswordSecurely(passBytes)
                    resetFailedAttempts()
                    proceedToMain(passBytes)
                } else {
                    SecurityUtils.clear(passBytes)
                    handleFailedAttempt()
                }
            } else {
                Toast.makeText(this, "Please enter a password", Toast.LENGTH_SHORT).show()
            }
        }

        secretWipe.setOnClickListener {
            secretClickCount++
        }

        if (ThemeManager.getBiometricsEnabled(this)) {
            promptForBiometrics()
        }
    }

    private fun promptForBiometrics() {
        val canAuthenticate = BiometricManager.from(this)
            .canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK)
        if (canAuthenticate != BiometricManager.BIOMETRIC_SUCCESS) return

        val savedPass = getSavedPasswordSecurely() ?: return
        val savedPassWorks = validatePassword(savedPass)
        SecurityUtils.clear(savedPass)
        if (!savedPassWorks) {
            // Stored key cannot open the vault; forget it and fall back to the password.
            authPrefs.edit().remove(KEY_SAVED_PASS).apply()
            return
        }

        setupBiometrics()
        try {
            biometricPrompt.authenticate(promptInfo)
        } catch (e: Exception) {
            // No usable biometric hardware/dialog: fall back to the master password.
        }
    }

    private fun setupBiometrics() {
        executor = ContextCompat.getMainExecutor(this)
        biometricPrompt = BiometricPrompt(this, executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    super.onAuthenticationSucceeded(result)
                    val savedPass = getSavedPasswordSecurely()
                    if (savedPass != null && validatePassword(savedPass)) {
                        resetFailedAttempts()
                        proceedToMain(savedPass)
                    } else {
                        // The stored key no longer opens the vault: forget it and ask for the password.
                        authPrefs.edit().remove(KEY_SAVED_PASS).apply()
                        SecurityUtils.clear(savedPass)
                        Toast.makeText(
                            this@LoginActivity,
                            "Biometric unlock is unavailable. Please enter your master password.",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    super.onAuthenticationError(errorCode, errString)
                }
                override fun onAuthenticationFailed() {
                    super.onAuthenticationFailed()
                }
            })

        promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Biometric Unlock")
            .setSubtitle("Unlock your vault using biometric credential")
            .setNegativeButtonText("Use Password")
            .build()
    }

    private fun savePasswordSecurely(password: ByteArray) {
        authPrefs.edit().putString(KEY_SAVED_PASS, android.util.Base64.encodeToString(password, android.util.Base64.DEFAULT)).apply()
    }

    private fun getSavedPasswordSecurely(): ByteArray? {
        val encoded = authPrefs.getString(KEY_SAVED_PASS, null) ?: return null
        return android.util.Base64.decode(encoded, android.util.Base64.DEFAULT)
    }

    private fun proceedToMain(password: ByteArray) {
        VaultApplication.shouldLock = false
        val intent = Intent(this, MainActivity::class.java)
        intent.putExtra("DB_PASSWORD", password)
        startActivity(intent)
        finish()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (secretClickCount >= 10) {
            when (keyCode) {
                KeyEvent.KEYCODE_VOLUME_DOWN -> {
                    volumeSequence = "DOWN"
                    return true
                }
                KeyEvent.KEYCODE_VOLUME_UP -> {
                    if (volumeSequence == "DOWN") {
                        secretClickCount = 0
                        volumeSequence = ""
                        showWipeConfirmation()
                        return true
                    }
                }
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun showWipeConfirmation() {
        AlertDialog.Builder(this)
            .setTitle("CRITICAL ACTION")
            .setMessage("Are You Absolutely Sure You Want To Wipe The Existing Database?")
            .setPositiveButton("YES") { _, _ ->
                wipeDatabase()
                Toast.makeText(this, "Vault Reset", Toast.LENGTH_LONG).show()
                startActivity(Intent(this, SetupActivity::class.java))
                finish()
            }
            .setNegativeButton("NO") { dialog, _ ->
                dialog.dismiss()
            }
            .setCancelable(false)
            .show()
    }

    private fun databaseExists(): Boolean {
        val dbFile = getDatabasePath(DATABASE_NAME)
        return dbFile != null && dbFile.exists()
    }

    private fun handleFailedAttempt() {
        // Stored in preferences so the counter survives screen recreation and app restarts.
        val attempts = authPrefs.getInt(KEY_FAILED_ATTEMPTS, 0) + 1
        authPrefs.edit().putInt(KEY_FAILED_ATTEMPTS, attempts).apply()

        if (attempts == MAX_ATTEMPTS - 1) {
            AlertDialog.Builder(this)
                .setTitle("SECURITY WARNING")
                .setMessage("Final Warning: You have one attempt remaining. If the next password is incorrect, the vault database will be permanently wiped for security.")
                .setPositiveButton("I Understand", null)
                .show()
        } else if (attempts >= MAX_ATTEMPTS) {
            wipeDatabase()
            Toast.makeText(this, "Vault wiped due to security breach", Toast.LENGTH_LONG).show()
            startActivity(Intent(this, SetupActivity::class.java))
            finish()
        } else {
            Toast.makeText(this, "Incorrect password. Attempt $attempts/$MAX_ATTEMPTS", Toast.LENGTH_SHORT).show()
        }
    }

    private fun resetFailedAttempts() {
        if (authPrefs.contains(KEY_FAILED_ATTEMPTS)) {
            authPrefs.edit().remove(KEY_FAILED_ATTEMPTS).apply()
        }
    }

    private fun wipeDatabase() {
        val dbFile = getDatabasePath(DATABASE_NAME)
        val dir = dbFile.parentFile
        if (dir != null) {
            listOf(DATABASE_NAME, "$DATABASE_NAME-wal", "$DATABASE_NAME-shm", "$DATABASE_NAME-journal").forEach { name ->
                val file = File(dir, name)
                if (file.exists()) {
                    file.delete()
                }
            }
        }
        authPrefs.edit().clear().apply()
        VaultApplication.dbPassword = null
    }

    private fun validatePassword(password: ByteArray): Boolean {
        return try {
            val dbHelper = DatabaseHelper(this, password)
            val db = dbHelper.readableDatabase
            val cursor = db.rawQuery("SELECT count(*) FROM sqlite_master", null)
            cursor.moveToFirst()
            cursor.close()
            db.close()
            dbHelper.close()
            true
        } catch (e: Exception) {
            false
        }
    }
}
