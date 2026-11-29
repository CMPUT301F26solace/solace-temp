/**
 * CampsiteRulesAgreementSection.kt
 *
 * Purpose: Reusable Compose component displaying a campsite's rules and policies
 * inside a styled scrollable box along with a required agreement checkbox.
 */
package com.example.solace_temp.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.solace_temp.ui.theme.Neutral50
import com.example.solace_temp.ui.theme.Neutral600
import com.example.solace_temp.ui.theme.Neutral700
import com.example.solace_temp.ui.theme.Neutral900
import com.example.solace_temp.ui.theme.SolaceInnerCardShape
import com.example.solace_temp.ui.theme.SolaceTokens
import com.example.solace_temp.ui.theme.solaceCardBorder

const val DEFAULT_CAMPSITE_RULES_AND_POLICY =
    "Quiet hours 11 PM - 7 AM. Full refund if forest fire warning."

/**
 * Displays a campsite's [rulesAndPolicy] inside a scrollable bordered box and requires
 * the user to check the agreement [Checkbox] before proceeding with a reservation.
 */
@Composable
fun CampsiteRulesAgreementSection(
    rulesAndPolicy: String,
    agreedToRules: Boolean,
    onAgreedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val resolvedRules = rulesAndPolicy.ifBlank { DEFAULT_CAMPSITE_RULES_AND_POLICY }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(SolaceTokens.SpaceSM)
    ) {
        Text(
            text = "Campsite Rules & Policies",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = Neutral900
        )

        Surface(
            shape = SolaceInnerCardShape,
            color = Neutral50,
            border = solaceCardBorder(),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 72.dp, max = 160.dp)
                .testTag("rules_policy_box")
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(SolaceTokens.SpaceMD)
            ) {
                Text(
                    text = resolvedRules,
                    style = MaterialTheme.typography.bodySmall,
                    color = Neutral700,
                    modifier = Modifier.testTag("rules_policy_text")
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(
                checked = agreedToRules,
                onCheckedChange = onAgreedChange,
                modifier = Modifier.testTag("checkbox_agree_rules")
            )
            Spacer(modifier = Modifier.width(SolaceTokens.SpaceXS))
            Text(
                text = "I have read and agree to the campsite rules and policies.",
                style = MaterialTheme.typography.bodySmall,
                color = if (agreedToRules) Neutral900 else Neutral600,
                modifier = Modifier
                    .weight(1f)
                    .clickable { onAgreedChange(!agreedToRules) }
            )
        }
    }
}
