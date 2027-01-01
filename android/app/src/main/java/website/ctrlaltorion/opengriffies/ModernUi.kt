package website.ctrlaltorion.opengriffies

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarColors
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions

/** Material Symbols Rounded (outline) icon. */
@Composable
fun SymIcon(
    icon: Int,
    contentDescription: String? = null,
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
) {
    Icon(painterResource(icon), contentDescription = contentDescription, modifier = modifier, tint = tint)
}

/** Text preceded by a matching Material Symbols icon. */
@Composable
fun IconLabel(
    icon: Int,
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontWeight: FontWeight? = null,
    iconSize: Dp = if (fontSize != TextUnit.Unspecified) (fontSize.value + 2f).dp else 16.dp,
) {
    val tint = color.takeOrElse { LocalTextStyle.current.color.takeOrElse { LocalContentColor.current } }
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        SymIcon(icon, modifier = Modifier.size(iconSize), tint = tint)
        Text(text, color = color, fontSize = fontSize, fontWeight = fontWeight)
    }
}

@Composable
fun Button(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: ButtonColors = ButtonDefaults.buttonColors(),
    contentPadding: PaddingValues = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
    content: @Composable RowScope.() -> Unit,
) = androidx.compose.material3.Button(
    onClick = onClick,
    modifier = modifier,
    enabled = enabled,
    shape = RoundedCornerShape(16.dp),
    colors = colors,
    contentPadding = contentPadding,
    content = content,
)

@Composable
fun OutlinedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) = androidx.compose.material3.OutlinedButton(
    onClick = onClick,
    modifier = modifier,
    enabled = enabled,
    shape = RoundedCornerShape(16.dp),
    colors = ButtonDefaults.outlinedButtonColors(
        containerColor = CB.blue.copy(alpha = if (enabled) 0.06f else 0f),
        contentColor = CB.blue,
    ),
    border = BorderStroke(1.dp, if (enabled) CB.line else CB.line.copy(alpha = 0.5f)),
    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
    content = content,
)

@Composable
fun TextButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) = androidx.compose.material3.TextButton(
    onClick = onClick,
    modifier = modifier,
    enabled = enabled,
    shape = RoundedCornerShape(12.dp),
    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
    content = content,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TopAppBar(
    title: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    navigationIcon: @Composable () -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
    windowInsets: WindowInsets = TopAppBarDefaults.windowInsets,
    colors: TopAppBarColors = TopAppBarDefaults.topAppBarColors(containerColor = CB.background, titleContentColor = CB.text),
) {
    Column(modifier.fillMaxWidth()) {
        androidx.compose.material3.TopAppBar(
            title = {
                androidx.compose.material3.ProvideTextStyle(
                    LocalTextStyle.current.copy(fontWeight = FontWeight.SemiBold),
                    title,
                )
            },
            navigationIcon = navigationIcon,
            actions = actions,
            windowInsets = windowInsets,
            colors = colors,
        )
        HorizontalDivider(thickness = 0.5.dp, color = CB.line.copy(alpha = 0.6f))
    }
}

@Composable
fun OutlinedTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    label: (@Composable () -> Unit)? = null,
    placeholder: (@Composable () -> Unit)? = null,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    singleLine: Boolean = false,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    shape: Shape = RoundedCornerShape(16.dp),
) = androidx.compose.material3.OutlinedTextField(
    value = value,
    onValueChange = onValueChange,
    modifier = modifier,
    enabled = enabled,
    label = label,
    placeholder = placeholder,
    leadingIcon = leadingIcon,
    trailingIcon = trailingIcon,
    visualTransformation = visualTransformation,
    keyboardOptions = keyboardOptions,
    keyboardActions = keyboardActions,
    singleLine = singleLine,
    maxLines = if (singleLine) 1 else maxLines,
    shape = shape,
    colors = OutlinedTextFieldDefaults.colors(
        focusedContainerColor = CB.card,
        unfocusedContainerColor = CB.card,
        disabledContainerColor = CB.card.copy(alpha = 0.6f),
        focusedBorderColor = CB.blue,
        unfocusedBorderColor = CB.line,
        cursorColor = CB.blue,
    ),
)

@Composable
fun DropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) = androidx.compose.material3.DropdownMenu(
    expanded = expanded,
    onDismissRequest = onDismissRequest,
    shape = RoundedCornerShape(16.dp),
    containerColor = Color(0xFF202124),
    border = BorderStroke(1.dp, CB.line),
    content = content,
)

/** Fade and placement animation for lazily displayed list and grid items. */
@Composable
fun androidx.compose.foundation.lazy.LazyItemScope.AnimItem(content: @Composable () -> Unit) {
    androidx.compose.foundation.layout.Box(
        modifier = Modifier.animateItem(
            fadeInSpec = androidx.compose.animation.core.tween(200),
            placementSpec = androidx.compose.animation.core.spring(stiffness = 700f),
            fadeOutSpec = androidx.compose.animation.core.tween(150),
        ),
        propagateMinConstraints = true,
    ) { content() }
}

@Composable
fun androidx.compose.foundation.lazy.grid.LazyGridItemScope.AnimItem(content: @Composable () -> Unit) {
    androidx.compose.foundation.layout.Box(
        modifier = Modifier.animateItem(
            fadeInSpec = androidx.compose.animation.core.tween(200),
            placementSpec = androidx.compose.animation.core.spring(stiffness = 700f),
            fadeOutSpec = androidx.compose.animation.core.tween(150),
        ),
        propagateMinConstraints = true,
    ) { content() }
}

val LocalNavItemColors = androidx.compose.runtime.staticCompositionLocalOf<androidx.compose.material3.NavigationBarItemColors> {
    error("Navigation item colors not provided")
}
