package com.livesignalmap.mobile.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.livesignalmap.mobile.R
import com.livesignalmap.mobile.ui.theme.SignalSpacing

@Composable
internal fun MobileOperatorSelector(
    operators: List<String>,
    selectedOperator: String?,
    onOperator: (String?) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    val allOperators = stringResource(R.string.map_all_operators)
    val filterLabel = stringResource(R.string.map_operator_filter)
    Box(modifier) {
        OutlinedButton(
            onClick = { expanded = true },
            modifier = Modifier.fillMaxWidth().heightIn(min = SignalSpacing.TouchTarget)
                .semantics { contentDescription = filterLabel },
            shape = MaterialTheme.shapes.small,
            contentPadding = PaddingValues(horizontal = SignalSpacing.Medium, vertical = SignalSpacing.Small)
        ) {
            Text(
                selectedOperator ?: allOperators,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Icon(Icons.Default.ArrowDropDown, contentDescription = null, modifier = Modifier.size(SignalSpacing.Icon))
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.widthIn(min = 200.dp, max = 320.dp).heightIn(max = 320.dp)
        ) {
            for (operator in listOf(null) + operators) {
                val isSelected = operator == selectedOperator
                DropdownMenuItem(
                    text = { Text(operator ?: allOperators) },
                    modifier = Modifier.semantics { selected = isSelected },
                    trailingIcon = if (isSelected) {
                        { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(SignalSpacing.CompactIcon)) }
                    } else null,
                    onClick = {
                        expanded = false
                        onOperator(operator)
                    }
                )
            }
        }
    }
}
