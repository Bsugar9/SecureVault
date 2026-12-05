package com.example.securedb

import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import androidx.lifecycle.Lifecycle
import android.view.View
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import com.google.android.material.card.MaterialCardView

class SettingsActivity : BaseActivity() {

    private var currentBtnHue = 200
    private var currentBtnSat = 80
    private var currentBtnVal = 90
    private var currentBorderHue = 0
    private var currentBorderSat = 70
    private var currentBorderVal = 100
    private var currentGlow = 10
    private var currentRadius = 12
    private var currentFontSize = 16
    private var currentFontType = "DEFAULT"
    private var currentAnimation = "None"
    private var currentAnimAll = false
    private var selectedBgUri: String? = null
    private var currentScaleType = "CENTER_CROP"

    private lateinit var previewButton: Button
    private lateinit var previewEditText: EditText
    private lateinit var previewCard: MaterialCardView
    private lateinit var previewCardText: TextView
    private lateinit var previewAnimation: AnimationView

    private val pickImageLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        uri?.let {
            contentResolver.takePersistableUriPermission(it, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            selectedBgUri = it.toString()
            updatePreview()
        }
    }

    private var pendingExportPassword: String? = null
    private var pendingExportOutcome: Result<VaultBackup.ExportSummary>? = null
    private var pendingImportOutcome: Result<VaultBackup.ImportSummary>? = null

    private val exportVaultLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri: Uri? ->
        val password = pendingExportPassword
        pendingExportPassword = null
        if (uri != null && password != null) exportVault(uri, password)
    }

    private val importVaultLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        uri?.let { promptImportPassword(it) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)

        previewButton = findViewById(R.id.previewButton)
        previewEditText = findViewById(R.id.previewEditText)
        previewCard = findViewById(R.id.previewCard)
        previewCardText = findViewById(R.id.previewCardText)
        previewAnimation = findViewById(R.id.previewAnimation)

        val seekBtnHue = findViewById<SeekBar>(R.id.seekBtnHue)
        val seekBtnSat = findViewById<SeekBar>(R.id.seekBtnSat)
        val seekBtnVal = findViewById<SeekBar>(R.id.seekBtnVal)
        val seekBorderHue = findViewById<SeekBar>(R.id.seekBorderHue)
        val seekBorderSat = findViewById<SeekBar>(R.id.seekBorderSat)
        val seekBorderVal = findViewById<SeekBar>(R.id.seekBorderVal)
        val seekGlow = findViewById<SeekBar>(R.id.seekGlow)
        val seekRadius = findViewById<SeekBar>(R.id.seekRadius)
        val seekFontSize = findViewById<SeekBar>(R.id.seekFontSize)
        val spinnerFont = findViewById<Spinner>(R.id.spinnerFont)
        val spinnerAnim = findViewById<Spinner>(R.id.spinnerAnimation)
        val spinnerScale = findViewById<Spinner>(R.id.spinnerScaleType)
        val checkAnimAll = findViewById<CheckBox>(R.id.checkAnimAll)
        val checkPreventScreenshots = findViewById<CheckBox>(R.id.checkPreventScreenshots)
        val checkBiometrics = findViewById<CheckBox>(R.id.checkBiometrics)
        val checkAutoLock = findViewById<CheckBox>(R.id.checkAutoLock)
        val btnSelectImg = findViewById<Button>(R.id.btnSelectImage)
        val btnExport = findViewById<Button>(R.id.btnExportVault)
        val btnImport = findViewById<Button>(R.id.btnImportVault)
        val btnSave = findViewById<Button>(R.id.btnSaveTheme)

        // Load current values
        currentBtnHue = ThemeManager.getBtnHue(this)
        currentBtnSat = ThemeManager.getBtnSat(this)
        currentBtnVal = ThemeManager.getBtnVal(this)
        currentBorderHue = ThemeManager.getBorderHue(this)
        currentBorderSat = ThemeManager.getBorderSat(this)
        currentBorderVal = ThemeManager.getBorderVal(this)
        currentGlow = ThemeManager.getGlow(this)
        currentRadius = ThemeManager.getRadius(this)
        currentFontSize = ThemeManager.getFontSize(this)
        currentFontType = ThemeManager.getFontType(this)
        currentAnimation = ThemeManager.getAnimation(this)
        currentAnimAll = ThemeManager.getAnimationAllScreens(this)
        selectedBgUri = ThemeManager.getBgImageUri(this)
        currentScaleType = ThemeManager.getBgScaleType(this)

        seekBtnHue.progress = currentBtnHue
        seekBtnSat.progress = currentBtnSat
        seekBtnVal.progress = currentBtnVal
        seekBorderHue.progress = currentBorderHue
        seekBorderSat.progress = currentBorderSat
        seekBorderVal.progress = currentBorderVal
        seekGlow.progress = currentGlow
        seekRadius.progress = currentRadius
        seekFontSize.progress = currentFontSize
        checkAnimAll.isChecked = currentAnimAll
        checkPreventScreenshots.isChecked = ThemeManager.getPreventScreenshots(this)
        checkBiometrics.isChecked = ThemeManager.getBiometricsEnabled(this)
        checkAutoLock.isChecked = ThemeManager.getAutoLock(this)

        setupSpinner(spinnerScale, arrayOf("CENTER_CROP", "FIT_CENTER", "FIT_XY", "CENTER_INSIDE"), currentScaleType) { currentScaleType = it }
        setupSpinner(spinnerFont, arrayOf("DEFAULT", "MONOSPACE", "SERIF", "SANS_SERIF"), currentFontType) { currentFontType = it }
        setupSpinner(spinnerAnim, arrayOf("None", "Fireworks", "Digital Rain", "Bolt Lightning", "Starfield", "Lava", "Tornado", "Wormhole", "Northern Lights"), currentAnimation) { 
            currentAnimation = it
            previewAnimation.setAnimation(it)
        }

        btnSelectImg.setOnClickListener { pickImageLauncher.launch("image/*") }
        btnExport.setOnClickListener {
            promptMasterPassword("Export Vault") { password ->
                pendingExportPassword = password
                exportVaultLauncher.launch("secure_vault_backup.svb")
            }
        }
        btnImport.setOnClickListener { importVaultLauncher.launch(arrayOf("*/*")) }

        updatePreview()

        seekBtnHue.setOnSeekBarChangeListener(createListener { currentBtnHue = it })
        seekBtnSat.setOnSeekBarChangeListener(createListener { currentBtnSat = it })
        seekBtnVal.setOnSeekBarChangeListener(createListener { currentBtnVal = it })
        seekBorderHue.setOnSeekBarChangeListener(createListener { currentBorderHue = it })
        seekBorderSat.setOnSeekBarChangeListener(createListener { currentBorderSat = it })
        seekBorderVal.setOnSeekBarChangeListener(createListener { currentBorderVal = it })
        seekGlow.setOnSeekBarChangeListener(createListener { currentGlow = it })
        seekRadius.setOnSeekBarChangeListener(createListener { currentRadius = it })
        seekFontSize.setOnSeekBarChangeListener(createListener { currentFontSize = it })

        previewButton.setOnClickListener { showColorCodeDialog() }

        btnSave.setOnClickListener {
            ThemeManager.saveTheme(this, currentBtnHue, currentBtnSat, currentBtnVal, currentBorderHue, currentBorderSat, currentBorderVal, currentGlow, currentRadius, currentAnimation, checkAnimAll.isChecked, currentFontType, currentFontSize, selectedBgUri, currentScaleType)
            ThemeManager.saveSecuritySettings(this, checkPreventScreenshots.isChecked, checkBiometrics.isChecked, checkAutoLock.isChecked)
            ThemeManager.applySecurityFlags(this)
            Toast.makeText(this, "Settings Saved!", Toast.LENGTH_SHORT).show()
            finish()
        }
    }

    override fun onResume() {
        super.onResume()
        pendingExportOutcome?.let { outcome ->
            pendingExportOutcome = null
            showExportOutcome(outcome)
        }
        pendingImportOutcome?.let { outcome ->
            pendingImportOutcome = null
            showImportOutcome(outcome)
        }
    }

    /**
     * Writes an encrypted backup using the master password that was just verified.
     */
    private fun exportVault(destUri: Uri, masterPassword: String) {
        Thread {
            val outcome = runCatching {
                val output = contentResolver.openOutputStream(destUri)
                    ?: error("Could not open the selected file")
                output.use { VaultBackup.export(this, masterPassword, it) }
            }
            runOnUiThread {
                if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                    showExportOutcome(outcome)
                } else {
                    pendingExportOutcome = outcome
                }
            }
        }.start()
    }

    private fun showExportOutcome(outcome: Result<VaultBackup.ExportSummary>) {
        if (isFinishing || isDestroyed) return
        outcome.onSuccess { summary ->
            AlertDialog.Builder(this)
                .setTitle("Export Complete")
                .setMessage(
                    "${summary.entries} entries from ${summary.categories} categories are now " +
                        "encrypted in this backup. You will need your master password to import it."
                )
                .setPositiveButton("OK", null)
                .show()
        }.onFailure { error ->
            Toast.makeText(this, "Export failed: ${error.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun showImportOutcome(outcome: Result<VaultBackup.ImportSummary>) {
        if (isFinishing || isDestroyed) return
        outcome.onSuccess { summary ->
            AlertDialog.Builder(this)
                .setTitle("Import Complete")
                .setMessage(buildImportMessage(summary))
                .setPositiveButton("OK", null)
                .show()
        }.onFailure { error ->
            val message = when (error) {
                is VaultBackup.WrongPasswordException ->
                    "This backup was encrypted with a different master password."
                is VaultBackup.InvalidBackupException -> error.message
                else -> "Import failed: ${error.message}"
            }
            AlertDialog.Builder(this)
                .setTitle("Import Failed")
                .setMessage(message)
                .setPositiveButton("OK", null)
                .show()
        }
    }

    /**
     * A backup can only be imported with the password it was encrypted with, which is also
     * this vault's master password, so both are checked before anything is written.
     */
    private fun promptImportPassword(sourceUri: Uri) {
        val view = layoutInflater.inflate(R.layout.dialog_verify_password, null)
        val input = view.findViewById<EditText>(R.id.verifyPasswordInput)
        ThemeManager.applyThemeToEditText(input)

        AlertDialog.Builder(this)
            .setTitle("Import Backup")
            .setMessage("Enter the master password this backup was encrypted with.")
            .setView(view)
            .setPositiveButton("Import") { _, _ ->
                val password = input.text.toString()
                if (password.isEmpty()) {
                    Toast.makeText(this, "Please enter a password", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                if (!validateMasterPassword(password)) {
                    Toast.makeText(this, "That is not this vault's master password", Toast.LENGTH_LONG).show()
                    return@setPositiveButton
                }
                importVault(sourceUri, password)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun importVault(sourceUri: Uri, masterPassword: String) {
        Thread {
            val outcome = runCatching {
                val input = contentResolver.openInputStream(sourceUri)
                    ?: error("Could not open the selected file")
                input.use { VaultBackup.import(this, masterPassword, it) }
            }
            runOnUiThread {
                if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                    showImportOutcome(outcome)
                } else {
                    pendingImportOutcome = outcome
                }
            }
        }.start()
    }

    private fun buildImportMessage(summary: VaultBackup.ImportSummary): String {
        val builder = StringBuilder()
        builder.append("${summary.addedEntries} entries imported")
        if (summary.addedCategories > 0) builder.append(" into ${summary.addedCategories} new categories")
        builder.append('.')
        if (summary.skippedEntries > 0) {
            builder.append("\n\n${summary.skippedEntries} entries were skipped because they already exist in the vault.")
        }
        return builder.toString()
    }

    /**
     * Asks for the master password and only continues when it opens the vault database.
     */
    private fun promptMasterPassword(title: String, onVerified: (String) -> Unit) {
        val view = layoutInflater.inflate(R.layout.dialog_verify_password, null)
        val input = view.findViewById<EditText>(R.id.verifyPasswordInput)
        ThemeManager.applyThemeToEditText(input)

        AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage(R.string.verify_msg)
            .setView(view)
            .setPositiveButton("Verify") { _, _ ->
                val password = input.text.toString()
                if (password.isEmpty()) {
                    Toast.makeText(this, "Please enter a password", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                if (validateMasterPassword(password)) {
                    onVerified(password)
                } else {
                    Toast.makeText(this, "Incorrect Master Password", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun validateMasterPassword(password: String): Boolean {
        val passBytes = password.toByteArray()
        return try {
            val helper = DatabaseHelper(this, passBytes)
            val db = helper.readableDatabase
            val cursor = db.rawQuery("SELECT count(*) FROM sqlite_master", null)
            cursor.moveToFirst()
            cursor.close()
            db.close()
            helper.close()
            true
        } catch (e: Exception) {
            false
        } finally {
            SecurityUtils.clear(passBytes)
        }
    }

    private fun setupSpinner(spinner: Spinner, items: Array<String>, current: String, onSelect: (String) -> Unit) {
        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, items)
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        spinner.adapter = adapter
        spinner.setSelection(items.indexOf(current))
        spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p0: AdapterView<*>?, p1: View?, position: Int, p3: Long) {
                onSelect(items[position])
                updatePreview()
            }
            override fun onNothingSelected(p0: AdapterView<*>?) {}
        }
    }

    private fun showColorCodeDialog() {
        val input = EditText(this)
        input.hint = "#RRGGBB"
        AlertDialog.Builder(this)
            .setTitle("Set Button Hue")
            .setView(input)
            .setPositiveButton("Apply") { _, _ ->
                try {
                    val color = Color.parseColor(input.text.toString())
                    val hsv = FloatArray(3)
                    Color.colorToHSV(color, hsv)
                    currentBtnHue = hsv[0].toInt()
                    currentBtnSat = (hsv[1] * 100).toInt()
                    currentBtnVal = (hsv[2] * 100).toInt()
                    
                    findViewById<SeekBar>(R.id.seekBtnHue).progress = currentBtnHue
                    findViewById<SeekBar>(R.id.seekBtnSat).progress = currentBtnSat
                    findViewById<SeekBar>(R.id.seekBtnVal).progress = currentBtnVal
                    
                    updatePreview()
                } catch (e: Exception) {
                    Toast.makeText(this, "Invalid Code", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun createListener(update: (Int) -> Unit) = object : SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(p0: SeekBar?, progress: Int, p2: Boolean) {
            update(progress)
            updatePreview()
        }
        override fun onStartTrackingTouch(p0: SeekBar?) {}
        override fun onStopTrackingTouch(p0: SeekBar?) {}
    }

    private fun updatePreview() {
        ThemeManager.applyThemeToButton(previewButton, currentBtnHue, currentBtnSat, currentBtnVal, currentGlow, currentRadius, currentFontType, currentFontSize)
        ThemeManager.applyThemeToEditText(previewEditText, currentBorderHue, currentBorderSat, currentBorderVal, currentGlow, currentRadius, currentFontType, currentFontSize)
        ThemeManager.applyThemeToCard(previewCard, currentBorderHue, currentBorderSat, currentBorderVal, currentRadius)
        ThemeManager.applyFontToView(previewCardText, currentFontType, currentFontSize)
        
        ThemeManager.applyThemeToButton(findViewById(R.id.btnExportVault), currentBtnHue, currentBtnSat, currentBtnVal, currentGlow, currentRadius, currentFontType, currentFontSize)
        ThemeManager.applyThemeToButton(findViewById(R.id.btnImportVault), currentBtnHue, currentBtnSat, currentBtnVal, currentGlow, currentRadius, currentFontType, currentFontSize)
        ThemeManager.applyThemeToButton(findViewById(R.id.btnSaveTheme), currentBtnHue, currentBtnSat, currentBtnVal, currentGlow, currentRadius, currentFontType, currentFontSize)
    }
}
