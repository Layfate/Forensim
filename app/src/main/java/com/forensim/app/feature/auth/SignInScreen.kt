package com.forensim.app.feature.auth

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.forensim.app.AppContainer
import com.forensim.app.R
import com.forensim.app.core.auth.EmailPolicy
import com.forensim.app.core.auth.PasswordPolicy
import com.forensim.app.core.designsystem.AuthDimens
import com.forensim.app.core.designsystem.Banner
import com.forensim.app.core.designsystem.IconButton
import com.forensim.app.core.designsystem.OutlinedTextField
import com.forensim.app.core.designsystem.Spacing
import com.forensim.app.core.designsystem.TextButton
import com.forensim.app.core.designsystem.Tone
import com.forensim.app.ui.appViewModel
import kotlinx.coroutines.launch

class SignInViewModel(private val c: AppContainer) : ViewModel() {
    var busy by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set
    var info by mutableStateOf<String?>(null); private set
    private var providers: Set<String>? = null

    /** Wrong passwords in a row for [failedEmail]; resets on success or when another e-mail is used. */
    var failedAttempts by mutableIntStateOf(0); private set
    private var failedEmail = ""
    /** Set when the wrong password has been entered [RESET_PROMPT_AFTER] times: offers a reset link. */
    var offerReset by mutableStateOf<String?>(null); private set

    fun dismissResetOffer() { offerReset = null }

    init { viewModelScope.launch { providers = c.auth.enabledProviders() } }

    fun clearMessages() { error = null; info = null; c.auth.clearOAuthError() }

    /** [markNew] flags a brand-new account for first-run onboarding (true) or un-flags it if sign-up failed (false). */
    fun submit(createAccount: Boolean, email: String, password: String, name: String, markNew: (Boolean) -> Unit = {}) {
        clearMessages()
        emailProblem(createAccount, email)?.let { error = it.first; return }
        when {
            createAccount && name.trim().length < 2 -> { error = "Enter your full name."; return }
            createAccount && !PasswordPolicy.isValid(password) -> { error = "Your password doesn't meet all the requirements yet."; return }
            password.isEmpty() -> { error = "Enter your password."; return }
        }
        busy = true
        viewModelScope.launch {
            try {
                if (createAccount) {
                    // Flag before signing up: a successful sign-up switches straight to the app.
                    markNew(true)
                    if (!c.auth.signUp(email, password, name)) info = "Check your inbox to confirm your e-mail, then sign in."
                } else {
                    c.auth.signIn(email, password)
                    failedAttempts = 0
                }
            } catch (e: Exception) {
                if (createAccount) markNew(false)
                error = e.message ?: "Sign-in failed."
                // Only a wrong password counts (not being offline or a server problem).
                if (!createAccount && e is com.forensim.app.core.network.ApiException && e.status == 400 &&
                    e.message.contains("Incorrect e-mail or password", ignoreCase = true)) {
                    val key = email.trim().lowercase()
                    if (key != failedEmail) { failedEmail = key; failedAttempts = 0 }
                    failedAttempts++
                    // Ask at the 5th wrong password, then again every 5 more.
                    if (failedAttempts % RESET_PROMPT_AFTER == 0) offerReset = email.trim()
                }
            } finally {
                busy = false
            }
        }
    }

    /** Opens the provider's sign-in page in a secure browser tab (Custom Tabs + PKCE). */
    fun social(provider: String, label: String, open: (String) -> Unit) {
        clearMessages()
        busy = true
        viewModelScope.launch {
            try {
                val enabled = providers ?: c.auth.enabledProviders().also { providers = it }
                if (provider !in enabled) {
                    info = "$label sign-in isn't switched on for this school yet. Use e-mail for now, or ask your administrator."
                } else {
                    open(c.auth.oauthUrl(provider))
                }
            } catch (e: Exception) {
                error = e.message
            } finally {
                busy = false
            }
        }
    }

    /** True while a reset e-mail is being requested: blocks double taps, which would send two
     *  links and make Supabase invalidate both. */
    var resetBusy by mutableStateOf(false); private set

    fun resetPassword(email: String, onDone: () -> Unit) {
        if (resetBusy) return
        if (!EmailPolicy.isWellFormed(email)) { error = "Enter a valid e-mail address."; return }
        resetBusy = true
        viewModelScope.launch {
            try {
                c.auth.requestPasswordReset(email)
                failedAttempts = 0
                info = "A reset link is on its way to $email if that account exists. Open the newest e-mail and tap its link on this phone."
                onDone()
            } catch (e: Exception) {
                // Supabase allows one reset e-mail per minute per account.
                error = if ((e as? com.forensim.app.core.network.ApiException)?.status == 429 ||
                    e.message.orEmpty().contains("seconds", ignoreCase = true) || e.message.orEmpty().contains("rate", ignoreCase = true))
                    "A reset link was just sent. Wait a minute before asking for another one, and use the newest e-mail."
                else e.message ?: "Couldn't send the reset link. Try again."
                onDone()
            } finally {
                resetBusy = false
            }
        }
    }

    companion object {
        /** Wrong passwords in a row before the app offers to reset the password. */
        const val RESET_PROMPT_AFTER = 5

        /**
         * What is wrong with [email], with a corrected address to offer when it looks like a typo;
         * null when it is fine. New accounts must use a real provider ([EmailPolicy]); signing in
         * only needs a well-formed address, so older and staff accounts keep working.
         */
        fun emailProblem(createAccount: Boolean, email: String): Pair<String, String?>? = when {
            email.isBlank() -> "Enter your e-mail address." to null
            createAccount -> (EmailPolicy.checkNewAccount(email) as? EmailPolicy.Result.Invalid)?.let { it.message to it.suggestion }
            !EmailPolicy.isWellFormed(email) -> "Enter a valid e-mail address, for example juan.delacruz@gmail.com." to null
            else -> null
        }
    }
}

@Composable
fun SignInScreen() {
    val vm = appViewModel { SignInViewModel(it) }
    val container = com.forensim.app.ui.LocalAppContainer.current
    val oauthError by container.auth.oauthError.collectAsStateWithLifecycle()
    val signedOutMessage by container.auth.signedOutMessage.collectAsStateWithLifecycle()
    val oauthBusy by container.auth.oauthBusy.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var createAccount by rememberSaveable { mutableStateOf(false) }
    var email by rememberSaveable { mutableStateOf("") }
    // The e-mail is checked once the user leaves the field (or taps the button), then live while
    // they fix it, so the error never appears halfway through typing.
    var emailChecked by rememberSaveable { mutableStateOf(false) }
    var password by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf("") }
    val markNew: (Boolean) -> Unit = { new ->
        if (new) com.forensim.app.feature.onboarding.Onboarding.markPending(context, email)
        else com.forensim.app.feature.onboarding.Onboarding.clearPending(context, email)
    }
    var showPassword by rememberSaveable { mutableStateOf(false) }
    var resetOpen by rememberSaveable { mutableStateOf(false) }
    var legal by rememberSaveable { mutableStateOf<com.forensim.app.feature.legal.LegalDocument?>(null) }
    legal?.let { doc ->
        com.forensim.app.feature.legal.LegalScreen(doc, onBack = { legal = null })
        return
    }
    val busy = vm.busy || oauthBusy
    val openTab: (String) -> Unit = { url ->
        CustomTabsIntent.Builder().setShowTitle(true).build().launchUrl(context, Uri.parse(url))
    }
    val switchMode: (Boolean) -> Unit = { create -> createAccount = create; emailChecked = false; vm.clearMessages() }
    BackHandler(enabled = createAccount) { switchMode(false) }
    val emailIssue = if (emailChecked && email.isNotBlank()) SignInViewModel.emailProblem(createAccount, email) else null
    val submit = {
        emailChecked = true
        if (SignInViewModel.emailProblem(createAccount, email) == null) vm.submit(createAccount, email, password, name, markNew)
        else vm.clearMessages()
    }
    val canSubmit = email.isNotBlank() && password.isNotBlank() &&
        (!createAccount || (PasswordPolicy.isValid(password) && name.isNotBlank()))

    AuthScaffold(
        // Sign up gets a back arrow; Sign in is the root screen.
        topBar = if (createAccount) {
            {
                IconButton(onClick = { switchMode(false) }, modifier = Modifier.offset(x = (-12).dp)) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = stringResource(R.string.auth_back_to_sign_in))
                }
            }
        } else null,
        footer = {
            if (createAccount) AuthSwitchPrompt(stringResource(R.string.already_have_account), stringResource(R.string.sign_in)) { switchMode(false) }
            else AuthSwitchPrompt(stringResource(R.string.new_to_forensim), stringResource(R.string.auth_sign_up)) { switchMode(true) }
            Spacer(Modifier.height(Spacing.sm))
            LegalFooter(createAccount, onOpen = { legal = it })
        },
    ) {
        if (createAccount) {
            AuthHeader(stringResource(R.string.auth_join_title), stringResource(R.string.new_accounts_note))
        } else {
            AuthHeader(stringResource(R.string.auth_welcome), stringResource(R.string.auth_sign_in_prompt))
        }
        Spacer(Modifier.height(AuthDimens.SectionGap))

        Column(verticalArrangement = Arrangement.spacedBy(AuthDimens.FieldGap)) {
            if (createAccount) {
                AuthTextField(
                    label = stringResource(R.string.full_name), value = name, onValueChange = { name = it },
                    placeholder = stringResource(R.string.full_name_placeholder), contentType = ContentType.PersonFullName,
                    keyboardOptions = KeyboardOptions(capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Words, imeAction = ImeAction.Next),
                )
            }
            AuthTextField(
                label = stringResource(R.string.email_label), value = email, onValueChange = { email = it.trim() },
                placeholder = stringResource(R.string.email_placeholder),
                contentType = if (createAccount) ContentType.NewUsername else ContentType.Username,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
                modifier = Modifier.onFocusChanged { if (!it.hasFocus && email.isNotBlank()) emailChecked = true },
                error = emailIssue?.first,
                errorAction = emailIssue?.second?.let { fixed -> "Use $fixed" to { email = fixed } },
            )
            AuthPasswordField(
                label = stringResource(R.string.password), value = password, onValueChange = { password = it },
                placeholder = stringResource(if (createAccount) R.string.new_password_placeholder else R.string.password_placeholder),
                visible = showPassword, onToggleVisible = { showPassword = !showPassword },
                contentType = if (createAccount) ContentType.NewPassword else ContentType.Password,
                onDone = submit,
            )
        }

        if (createAccount) {
            Spacer(Modifier.height(Spacing.sm + Spacing.xs))
            PasswordRequirements(password)
        } else {
            // The 48 dp touch target already gives this row its spacing.
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                AuthTextAction(stringResource(R.string.forgot_password), Modifier.offset(x = Spacing.xs)) { resetOpen = true }
            }
        }

        (vm.error ?: oauthError)?.let { Spacer(Modifier.height(Spacing.md)); Banner(it, Tone.ERROR) }
        vm.info?.let { Spacer(Modifier.height(Spacing.md)); Banner(it, Tone.PRIMARY) }
        if (vm.info == null) signedOutMessage?.let { Spacer(Modifier.height(Spacing.md)); Banner(it, Tone.SUCCESS) }

        Spacer(Modifier.height(if (createAccount) AuthDimens.SectionGap else Spacing.sm))
        AuthPrimaryButton(
            text = stringResource(if (createAccount) R.string.auth_sign_up else R.string.auth_continue),
            enabled = canSubmit, loading = busy, onClick = submit,
        )
        Spacer(Modifier.height(AuthDimens.SectionGap))
        AuthDivider(stringResource(R.string.auth_or))
        Spacer(Modifier.height(AuthDimens.SectionGap))
        SocialButtons(
            enabled = !busy,
            onGoogle = { vm.social("google", "Google", openTab) },
            onFacebook = { vm.social("facebook", "Facebook", openTab) },
        )
    }

    // After 5 wrong passwords: "Forgot your password?" with a one-tap reset link to that e-mail.
    vm.offerReset?.let { target ->
        AlertDialog(
            onDismissRequest = vm::dismissResetOffer,
            title = { Text(stringResource(R.string.wrong_password_title)) },
            text = { Text(stringResource(R.string.wrong_password_body, vm.failedAttempts, target)) },
            confirmButton = {
                TextButton(onClick = { vm.resetPassword(target) { vm.dismissResetOffer() } }, enabled = !vm.resetBusy) {
                    Text(stringResource(R.string.wrong_password_reset) + if (vm.resetBusy) "\u2026" else "")
                }
            },
            dismissButton = { TextButton(onClick = vm::dismissResetOffer, enabled = !vm.resetBusy) { Text(stringResource(R.string.not_now)) } },
        )
    }

    if (resetOpen) {
        var resetEmail by rememberSaveable { mutableStateOf(email) }
        AlertDialog(
            onDismissRequest = { resetOpen = false },
            title = { Text(stringResource(R.string.reset_your_password)) },
            text = {
                Column {
                    Text(stringResource(R.string.reset_body))
                    Spacer(Modifier.height(Spacing.sm))
                    OutlinedTextField(value = resetEmail, onValueChange = { resetEmail = it.trim() }, label = { Text(stringResource(R.string.email_label)) }, singleLine = true,
                        shape = AuthDimens.Shape, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email))
                }
            },
            confirmButton = {
                TextButton(onClick = { vm.resetPassword(resetEmail) { resetOpen = false } }, enabled = !vm.resetBusy) {
                    Text(if (vm.resetBusy) stringResource(R.string.send_link) + "\u2026" else stringResource(R.string.send_link))
                }
            },
            dismissButton = { TextButton(onClick = { resetOpen = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/** Password rules for the reset-password page; same indicator as Sign up. */
@Composable
internal fun PasswordChecklist(password: String) = PasswordRequirements(password)
