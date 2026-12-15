package com.forensim.app.feature.auth

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.forensim.app.R
import com.forensim.app.core.auth.PasswordPolicy
import com.forensim.app.core.designsystem.AuthDimens
import com.forensim.app.core.designsystem.AuthType
import com.forensim.app.core.designsystem.ForensimMark
import com.forensim.app.core.designsystem.ForensimTheme
import com.forensim.app.core.designsystem.IconButton
import com.forensim.app.core.designsystem.LocalReducedMotion
import com.forensim.app.core.designsystem.Spacing
import com.forensim.app.core.designsystem.Weights
import com.forensim.app.core.designsystem.forensimFieldColors
import com.forensim.app.feature.legal.LegalDocument

/*
 * Building blocks of the Sign in and Sign up screens. Sizes come from AuthDimens and type from
 * AuthType; colours from the (monochrome) colour scheme. Heights are minimums so everything grows
 * with the system font scale instead of clipping.
 */

/**
 * Page frame: respects the safe areas (status bar, cut-out, navigation bar, keyboard), scrolls when
 * the content is taller than the screen, caps the width on tablets, and pins [footer] to the bottom
 * when there is room.
 */
@Composable
internal fun AuthScaffold(
    topBar: (@Composable () -> Unit)? = null,
    footer: @Composable ColumnScope.() -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    BoxWithConstraints(
        Modifier.fillMaxSize().background(cs.background).windowInsetsPadding(WindowInsets.safeDrawing),
        contentAlignment = Alignment.TopCenter,
    ) {
        val viewport = maxHeight
        // SpaceBetween over a min-height of one screen: footer sits at the bottom when the content
        // is short, and simply follows it (scrolling) when the content is taller.
        Column(
            Modifier.widthIn(max = AuthDimens.MaxContentWidth).fillMaxWidth()
                .verticalScroll(rememberScrollState()).heightIn(min = viewport)
                .padding(horizontal = AuthDimens.ScreenPadding),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Column {
                if (topBar != null) Box(Modifier.fillMaxWidth().heightIn(min = Spacing.touchTarget), contentAlignment = Alignment.CenterStart) { topBar() }
                else Spacer(Modifier.height(AuthDimens.SectionGap))
                content()
            }
            Column(Modifier.fillMaxWidth().padding(top = AuthDimens.SectionGap, bottom = Spacing.md), horizontalAlignment = Alignment.CenterHorizontally) {
                footer()
            }
        }
    }
}

/** Logo, heading and one line of description, left-aligned. */
@Composable
internal fun AuthHeader(title: String, description: String) {
    val cs = MaterialTheme.colorScheme
    com.forensim.app.core.designsystem.ForensimAppIcon(AuthDimens.Logo)
    Spacer(Modifier.height(AuthDimens.SectionGap))
    Text(title, style = AuthType.Heading, color = cs.onBackground, modifier = Modifier.semantics { heading() })
    Spacer(Modifier.height(AuthDimens.HeadingGap))
    Text(description, style = AuthType.Description, color = cs.onSurfaceVariant)
}

/** Monochrome field colours: ink focus outline and cursor, neutral placeholder. */
@Composable
private fun authFieldColors() = MaterialTheme.colorScheme.let { cs ->
    forensimFieldColors().copy(
        focusedIndicatorColor = cs.onSurface,
        unfocusedIndicatorColor = cs.outline,
        cursorColor = cs.onSurface,
        // The placeholder is the field's name, so it has to be easy to read.
        focusedPlaceholderColor = cs.onSurfaceVariant,
        unfocusedPlaceholderColor = cs.onSurfaceVariant,
        focusedContainerColor = Color.Transparent,
        unfocusedContainerColor = Color.Transparent,
    )
}

/**
 * A slim text box with its [label] inside it until something is typed. The label is always the
 * field's TalkBack name. Built on BasicTextField because Material's own field has fixed padding
 * that makes it at least 56 dp tall.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun AuthTextField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    contentType: ContentType,
    modifier: Modifier = Modifier,
    keyboardOptions: KeyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    trailingIcon: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
    /** Shown in red under the field, which also turns red; null when the value is fine. */
    error: String? = null,
    /** Optional one-tap fix under the error, e.g. "Use juan@gmail.com". */
    errorAction: Pair<String, () -> Unit>? = null,
) {
    val cs = MaterialTheme.colorScheme
    Column(modifier.fillMaxWidth()) {
        val interaction = remember { MutableInteractionSource() }
        val colors = authFieldColors()
        BasicTextField(
            value = value, onValueChange = onValueChange, singleLine = true, enabled = enabled,
            textStyle = AuthType.Input.copy(color = cs.onSurface),
            cursorBrush = SolidColor(if (error != null) cs.error else cs.onSurface),
            visualTransformation = visualTransformation,
            keyboardOptions = keyboardOptions, keyboardActions = keyboardActions,
            interactionSource = interaction,
            modifier = Modifier.fillMaxWidth().heightIn(min = AuthDimens.InputHeight).semantics {
                this.contentDescription = label
                this.contentType = contentType
                if (error != null) error(error)
            },
            decorationBox = { inner ->
                OutlinedTextFieldDefaults.DecorationBox(
                    value = value, innerTextField = inner, enabled = enabled, singleLine = true,
                    visualTransformation = visualTransformation, interactionSource = interaction, isError = error != null,
                    placeholder = { Text(label, style = AuthType.Input, maxLines = 1) },
                    trailingIcon = trailingIcon, colors = colors,
                    contentPadding = PaddingValues(horizontal = Spacing.md, vertical = 12.dp),
                    container = {
                        OutlinedTextFieldDefaults.Container(enabled = enabled, isError = error != null,
                            interactionSource = interaction, colors = colors, shape = AuthDimens.Shape)
                    },
                )
            },
        )
        if (error != null) {
            Spacer(Modifier.height(6.dp))
            Text(error, style = AuthType.Requirement, color = cs.error,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            errorAction?.let { (text, onClick) -> AuthTextAction(text, Modifier.offset(x = (-Spacing.xs)), onClick = onClick) }
        }
    }
}

/** Password field with a show/hide toggle. */
@Composable
internal fun AuthPasswordField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    visible: Boolean,
    onToggleVisible: () -> Unit,
    contentType: ContentType,
    onDone: () -> Unit,
) {
    AuthTextField(
        label = label, value = value, onValueChange = onValueChange, contentType = contentType,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        trailingIcon = {
            IconButton(onClick = onToggleVisible) {
                Icon(
                    if (visible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                    contentDescription = stringResource(if (visible) R.string.hide_password else R.string.show_password),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
    )
}

/**
 * The main action: a solid block in the brand maroon, matching the app icon. Always tappable (except
 * while [loading]): tapping with something missing says what it is.
 */
@Composable
internal fun AuthPrimaryButton(text: String, loading: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    com.forensim.app.core.designsystem.Button(
        onClick = onClick, enabled = !loading, shape = AuthDimens.Shape,
        colors = ButtonDefaults.buttonColors(
            containerColor = cs.primary, contentColor = cs.onPrimary,
            // Only disabled while loading: keep the colour, so it doesn't flash grey.
            disabledContainerColor = cs.primary, disabledContentColor = cs.onPrimary,
        ),
        modifier = Modifier.fillMaxWidth().heightIn(min = AuthDimens.ButtonHeight).semantics { if (loading) contentDescription = text },
    ) {
        if (loading && !LocalReducedMotion.current) {
            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = cs.onPrimary)
        } else {
            Text(text, style = AuthType.Button, textAlign = TextAlign.Center)
        }
    }
}

/** A text link with a full 48 dp touch target. */
@Composable
internal fun AuthTextAction(text: String, modifier: Modifier = Modifier, underlined: Boolean = false, onClick: () -> Unit) {
    Box(
        modifier.heightIn(min = Spacing.touchTarget).clip(RoundedCornerShape(6.dp))
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = Spacing.xs),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = if (underlined) AuthType.Link.copy(textDecoration = TextDecoration.Underline) else AuthType.Link,
            color = MaterialTheme.colorScheme.onSurface)
    }
}

/** A thin rule with a word in the middle ("Or"). */
@Composable
internal fun AuthDivider(text: String) {
    val cs = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        HorizontalDivider(Modifier.weight(1f), color = cs.outlineVariant)
        Text(text, style = AuthType.Description, color = cs.onSurfaceVariant, modifier = Modifier.padding(horizontal = Spacing.md))
        HorizontalDivider(Modifier.weight(1f), color = cs.outlineVariant)
    }
}

/**
 * Google and Facebook buttons. Side by side normally; stacked on very narrow screens or at large
 * font scales, where two labels would not fit on one row.
 */
@Composable
internal fun SocialButtons(enabled: Boolean, onGoogle: () -> Unit, onFacebook: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val stack = maxWidth < AuthDimens.SocialStackBelow || LocalDensity.current.fontScale >= 1.5f
        if (stack) {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm + Spacing.xs)) {
                SocialButton("Google", R.drawable.ic_google, enabled, Modifier.fillMaxWidth(), onGoogle)
                SocialButton("Facebook", R.drawable.ic_facebook, enabled, Modifier.fillMaxWidth(), onFacebook)
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm + Spacing.xs)) {
                SocialButton("Google", R.drawable.ic_google, enabled, Modifier.weight(1f), onGoogle)
                SocialButton("Facebook", R.drawable.ic_facebook, enabled, Modifier.weight(1f), onFacebook)
            }
        }
    }
}

@Composable
private fun SocialButton(label: String, icon: Int, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Surface(
        onClick = onClick, enabled = enabled, shape = AuthDimens.Shape, color = Color.Transparent, contentColor = cs.onBackground,
        border = BorderStroke(1.dp, cs.outline),
        modifier = modifier.heightIn(min = AuthDimens.ButtonHeight).semantics(mergeDescendants = true) { contentDescription = "Continue with $label" },
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = Spacing.sm),
            horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
        ) {
            Image(painterResource(icon), contentDescription = null, modifier = Modifier.size(AuthDimens.SocialIcon))
            Spacer(Modifier.width(10.dp))
            Text(label, style = AuthType.Button, maxLines = 1)
        }
    }
}

/**
 * Live password rules: a four-step strength meter, then each rule with an empty circle that turns
 * into a green check once met. Strength changes are announced politely by TalkBack.
 */
@Composable
internal fun PasswordRequirements(password: String, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    val fx = ForensimTheme.colors
    val strength = PasswordPolicy.strength(password)
    val (steps, tint) = when (strength) {
        PasswordPolicy.Strength.EMPTY -> 0 to cs.outlineVariant
        PasswordPolicy.Strength.WEAK -> 1 to cs.error
        PasswordPolicy.Strength.FAIR -> 2 to fx.attention
        PasswordPolicy.Strength.GOOD -> 3 to fx.success
        PasswordPolicy.Strength.STRONG -> 4 to fx.success
    }
    Column(modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                repeat(4) { i ->
                    Box(Modifier.weight(1f).height(4.dp).clip(RoundedCornerShape(2.dp)).background(if (i < steps) tint else cs.outlineVariant))
                }
            }
            if (strength != PasswordPolicy.Strength.EMPTY) {
                Spacer(Modifier.width(Spacing.sm + Spacing.xs))
                Text(
                    stringResource(R.string.password_strength_value, strength.label), style = AuthType.Requirement,
                    color = cs.onSurfaceVariant, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
        }
        Spacer(Modifier.height(Spacing.sm + Spacing.xs))
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            PasswordPolicy.rules.forEach { rule -> RequirementRow(rule.label, rule.test(password)) }
        }
    }
}

@Composable
private fun RequirementRow(label: String, met: Boolean) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.semantics(mergeDescendants = true) { contentDescription = "$label: ${if (met) "met" else "not met"}" },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (met) Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = ForensimTheme.colors.success, modifier = Modifier.size(AuthDimens.RequirementIcon))
        else Icon(Icons.Outlined.RadioButtonUnchecked, contentDescription = null, tint = cs.outline, modifier = Modifier.size(AuthDimens.RequirementIcon))
        Spacer(Modifier.width(Spacing.sm))
        Text(label, style = AuthType.Requirement, color = if (met) cs.onSurface else cs.onSurfaceVariant)
    }
}

/** Sign in's two ways out, in the bottom corners: "Sign up" left, "Forgot password?" right. */
@Composable
internal fun AuthBottomLinks(left: String, onLeft: () -> Unit, right: String, onRight: () -> Unit) {
    // Wraps onto two lines when large text makes them too wide for one.
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        AuthTextAction(left, Modifier.offset(x = -Spacing.xs), underlined = true, onClick = onLeft)
        AuthTextAction(right, Modifier.offset(x = Spacing.xs), underlined = true, onClick = onRight)
    }
}

/** "Already have an account? Sign in": a quiet prompt with an underlined action. */
@Composable
internal fun AuthSwitchPrompt(prompt: String, action: String, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        Text(prompt, style = AuthType.Description, color = cs.onSurfaceVariant)
        Spacer(Modifier.width(Spacing.xs))
        Box(
            Modifier.heightIn(min = Spacing.touchTarget).clip(RoundedCornerShape(6.dp))
                .clickable(role = Role.Button, onClick = onClick).padding(horizontal = Spacing.xs),
            contentAlignment = Alignment.Center,
        ) {
            Text(action, style = AuthType.Link.copy(textDecoration = TextDecoration.Underline), color = cs.onBackground)
        }
    }
}

/**
 * Consent sentence with Terms of Use and Privacy Policy as links (Play Store requirement), then
 * the training disclaimer (Sign up only). Both 12 sp, centred.
 */
@Composable
internal fun LegalFooter(createAccount: Boolean, onOpen: (LegalDocument) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val terms = stringResource(R.string.terms_of_use)
    val privacy = stringResource(R.string.privacy_policy)
    val sentence = stringResource(if (createAccount) R.string.consent_create else R.string.consent_sign_in, terms, privacy)
    val linkStyle = TextLinkStyles(SpanStyle(color = cs.onSurface, fontWeight = Weights.Medium, textDecoration = TextDecoration.Underline))
    val text = androidx.compose.ui.text.buildAnnotatedString {
        append(sentence)
        listOf(terms to LegalDocument.TERMS, privacy to LegalDocument.PRIVACY).forEach { (label, doc) ->
            val start = sentence.indexOf(label)
            if (start >= 0) addLink(androidx.compose.ui.text.LinkAnnotation.Clickable(label, linkStyle) { onOpen(doc) }, start, start + label.length)
        }
    }
    Text(text, style = AuthType.Legal, color = cs.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
    // The disclaimer is shown where the account is created; Sign in keeps a single legal line.
    if (createAccount) {
        Spacer(Modifier.height(Spacing.sm))
        Text(stringResource(R.string.training_disclaimer), style = AuthType.Legal, color = cs.onSurfaceVariant,
            textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
    }
}
