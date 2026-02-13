package com.workprofile.launcher

import android.app.ActivityManager
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import android.widget.ViewFlipper
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import com.google.android.material.textfield.TextInputEditText

/**
 * PasswordActivity - Gate for accessing the Sandbox.
 * 
 * Three screens via ViewFlipper:
 * 0 = First-time setup (create password + security Q&A)
 * 1 = Login (enter password)
 * 2 = Forgot password (security question → reset)
 */
class PasswordActivity : AppCompatActivity() {

    companion object {
        private const val TAG = "PasswordActivity"
    }

    private lateinit var passwordManager: PasswordManager
    private lateinit var viewFlipper: ViewFlipper

    // Setup screen views
    private lateinit var etSetupPassword: TextInputEditText
    private lateinit var etSetupConfirm: TextInputEditText
    private lateinit var spinnerQuestion: Spinner
    private lateinit var etSetupAnswer: TextInputEditText
    private lateinit var btnCreatePassword: MaterialButton

    // Login screen views
    private lateinit var etLoginPassword: TextInputEditText
    private lateinit var btnLogin: MaterialButton
    private lateinit var tvForgotPassword: TextView

    // Reset screen views
    private lateinit var tvSecurityQuestion: TextView
    private lateinit var etResetAnswer: TextInputEditText
    private lateinit var etNewPassword: TextInputEditText
    private lateinit var etNewPasswordConfirm: TextInputEditText
    private lateinit var btnResetPassword: MaterialButton
    private lateinit var tvBackToLogin: TextView

    private val securityQuestions = arrayOf(
        "What is your pet's name?",
        "What is your mother's maiden name?",
        "What city were you born in?",
        "What is your favorite movie?",
        "What was the name of your first school?",
        "What is your favorite food?",
        "What is your best friend's name?"
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_password)

        excludeFromRecents()

        passwordManager = PasswordManager(this)
        viewFlipper = findViewById(R.id.viewFlipper)

        initSetupScreen()
        initLoginScreen()
        initResetScreen()

        // Show correct screen
        if (passwordManager.isPasswordSet()) {
            viewFlipper.displayedChild = 1 // Login
        } else {
            viewFlipper.displayedChild = 0 // Setup
        }
    }

    private fun initSetupScreen() {
        etSetupPassword = findViewById(R.id.etSetupPassword)
        etSetupConfirm = findViewById(R.id.etSetupConfirm)
        spinnerQuestion = findViewById(R.id.spinnerQuestion)
        etSetupAnswer = findViewById(R.id.etSetupAnswer)
        btnCreatePassword = findViewById(R.id.btnCreatePassword)

        // Setup spinner with security questions
        val adapter = ArrayAdapter(this, R.layout.spinner_item, securityQuestions)
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        spinnerQuestion.adapter = adapter

        btnCreatePassword.setOnClickListener {
            createPassword()
        }
    }

    private fun initLoginScreen() {
        etLoginPassword = findViewById(R.id.etLoginPassword)
        btnLogin = findViewById(R.id.btnLogin)
        tvForgotPassword = findViewById(R.id.tvForgotPassword)

        btnLogin.setOnClickListener {
            loginWithPassword()
        }

        tvForgotPassword.setOnClickListener {
            showResetScreen()
        }
    }

    private fun initResetScreen() {
        tvSecurityQuestion = findViewById(R.id.tvSecurityQuestion)
        etResetAnswer = findViewById(R.id.etResetAnswer)
        etNewPassword = findViewById(R.id.etNewPassword)
        etNewPasswordConfirm = findViewById(R.id.etNewPasswordConfirm)
        btnResetPassword = findViewById(R.id.btnResetPassword)
        tvBackToLogin = findViewById(R.id.tvBackToLogin)

        btnResetPassword.setOnClickListener {
            resetPassword()
        }

        tvBackToLogin.setOnClickListener {
            viewFlipper.displayedChild = 1 // Back to login
        }
    }

    private fun createPassword() {
        val password = etSetupPassword.text.toString()
        val confirm = etSetupConfirm.text.toString()
        val answer = etSetupAnswer.text.toString().trim()

        if (password.length < 4) {
            etSetupPassword.error = "At least 4 characters"
            return
        }
        if (password != confirm) {
            etSetupConfirm.error = "Passwords don't match"
            return
        }
        if (answer.isEmpty()) {
            etSetupAnswer.error = "Required for password recovery"
            return
        }

        val question = securityQuestions[spinnerQuestion.selectedItemPosition]
        passwordManager.setPassword(password, question, answer)
        Toast.makeText(this, "Password created!", Toast.LENGTH_SHORT).show()
        openSandbox()
    }

    private fun loginWithPassword() {
        val password = etLoginPassword.text.toString()
        if (password.isEmpty()) {
            etLoginPassword.error = "Enter your password"
            return
        }
        if (passwordManager.verifyPassword(password)) {
            openSandbox()
        } else {
            etLoginPassword.error = "Wrong password"
            Toast.makeText(this, "Incorrect password", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showResetScreen() {
        tvSecurityQuestion.text = passwordManager.getSecurityQuestion()
        etResetAnswer.setText("")
        etNewPassword.setText("")
        etNewPasswordConfirm.setText("")
        viewFlipper.displayedChild = 2
    }

    private fun resetPassword() {
        val answer = etResetAnswer.text.toString().trim()
        val newPassword = etNewPassword.text.toString()
        val confirmNew = etNewPasswordConfirm.text.toString()

        if (answer.isEmpty()) {
            etResetAnswer.error = "Enter your answer"
            return
        }
        if (!passwordManager.verifySecurityAnswer(answer)) {
            etResetAnswer.error = "Incorrect answer"
            Toast.makeText(this, "Wrong answer", Toast.LENGTH_SHORT).show()
            return
        }
        if (newPassword.length < 4) {
            etNewPassword.error = "At least 4 characters"
            return
        }
        if (newPassword != confirmNew) {
            etNewPasswordConfirm.error = "Passwords don't match"
            return
        }

        passwordManager.resetPassword(newPassword)
        Toast.makeText(this, "Password reset! You can now log in.", Toast.LENGTH_SHORT).show()
        viewFlipper.displayedChild = 1
    }

    private fun openSandbox() {
        startActivity(Intent(this, SandboxActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS or
                Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_NO_HISTORY
            )
        })
        finish()
    }

    private fun excludeFromRecents() {
        try {
            val am = getSystemService(ACTIVITY_SERVICE) as ActivityManager
            for (task in am.appTasks) task.setExcludeFromRecents(true)
        } catch (e: Exception) { }
    }

    override fun onBackPressed() {
        // If on reset screen, go back to login. Otherwise, exit.
        if (viewFlipper.displayedChild == 2) {
            viewFlipper.displayedChild = 1
        } else {
            super.onBackPressed()
        }
    }
}
