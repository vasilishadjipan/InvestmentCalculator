package com.vasilis.investmentcalculator

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.vasilis.investmentcalculator.ui.components.AdBanner
import com.vasilis.investmentcalculator.ui.components.GrowthBarChart
import com.vasilis.investmentcalculator.ui.components.InvestmentBreakdownChart
import com.vasilis.investmentcalculator.ui.components.InvestmentInputFields
import com.vasilis.investmentcalculator.ui.components.ModeTabSelector
import com.vasilis.investmentcalculator.ui.components.ResultSummaryCard
import com.vasilis.investmentcalculator.ui.components.ScheduleTable

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InvestmentCalculatorScreen(
    showAds: Boolean = false,
    modifier: Modifier = Modifier,
    viewModel: InvestmentViewModel = viewModel(),
    onPrivacyOptionsClicked: (() -> Unit)? = null,
    privacyOptionsEnabled: Boolean = true
) {
    val uiState by viewModel.uiState.collectAsState()
    val scrollState = rememberScrollState()
    val resultsRequester = remember { BringIntoViewRequester() }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val locale = LocalLocale.current.platformLocale

    LaunchedEffect(locale) {
        viewModel.updateLocale(locale)
    }

    LaunchedEffect(uiState.input.mode) {
        AnalyticsHelper.logScreenView(uiState.input.mode.title)
    }

    LaunchedEffect(uiState.calculationId, uiState.hasCalculated) {
        if (uiState.hasCalculated) {
            withFrameNanos { }
            resultsRequester.bringIntoView()
        }
    }
    LaunchedEffect(uiState.input.mode) { scrollState.scrollTo(0) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.app_name),
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                expandedHeight = 48.dp,
                actions = {
                    if (onPrivacyOptionsClicked != null) {
                        var menuExpanded by remember { mutableStateOf(false) }
                        val menuLabel = stringResource(R.string.more_options)
                        val iconColor = MaterialTheme.colorScheme.onSurface
                        Box {
                            IconButton(
                                onClick = { menuExpanded = true },
                                modifier = Modifier.semantics { contentDescription = menuLabel }
                            ) {
                                Canvas(Modifier.size(24.dp)) {
                                    for (offset in -1..1) {
                                        drawCircle(
                                            color = iconColor,
                                            radius = 2.dp.toPx(),
                                            center = Offset(
                                                center.x,
                                                center.y + offset * 6.dp.toPx()
                                            )
                                        )
                                    }
                                }
                            }
                            DropdownMenu(
                                expanded = menuExpanded,
                                onDismissRequest = { menuExpanded = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.ad_privacy_options)) },
                                    enabled = privacyOptionsEnabled,
                                    onClick = {
                                        menuExpanded = false
                                        onPrivacyOptionsClicked()
                                    }
                                )
                            }
                        }
                    }
                }
            )
        },
        bottomBar = {
            if (showAds) {
                Column {
                    AdBanner()
                    Spacer(Modifier.navigationBarsPadding())
                }
            }
        },
        modifier = modifier
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding()
        ) {
            ModeTabSelector(
                selectedMode = uiState.input.mode,
                onModeSelected = { viewModel.updateMode(it) }
            )

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(scrollState)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Description Banner
                Text(
                    text = uiState.input.mode.description,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )

                // Editable Input Parameters
                InvestmentInputFields(
                    input = uiState.input,
                    inputState = uiState.inputState,
                    onTargetEndAmountChange = { viewModel.updateTargetEndAmount(it) },
                    onStartingAmountChange = { viewModel.updateStartingAmount(it) },
                    onInvestLengthYearsChange = { viewModel.updateInvestLengthYears(it) },
                    onInvestLengthMonthsChange = { viewModel.updateInvestLengthMonths(it) },
                    onInvestLengthDaysChange = { viewModel.updateInvestLengthDays(it) },
                    onReturnRatePercentChange = { viewModel.updateReturnRatePercent(it) },
                    onAdditionalContributionChange = { viewModel.updateAdditionalContribution(it) },
                    onContributionFrequencyChange = { viewModel.updateContributionFrequency(it) },
                    onContributionTimingChange = { viewModel.updateContributionTiming(it) },
                    onCompoundFrequencyChange = { viewModel.updateCompoundFrequency(it) }
                )

                // Calculate & Reset Action Buttons
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Button(
                        onClick = {
                            focusManager.clearFocus()
                            keyboard?.hide()
                            viewModel.calculateResult()
                        },
                        enabled = uiState.isFormValid && !uiState.isCalculating,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(
                            text = if (uiState.isCalculating) "Calculating…" else "Calculate",
                            fontWeight = FontWeight.Bold
                        )
                    }

                    OutlinedButton(
                        onClick = { viewModel.resetToDefaults() },
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.primary
                        ),
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(text = "Reset", fontWeight = FontWeight.Bold)
                    }
                }

                uiState.calculationError?.let { message ->
                    Text(text = message, color = MaterialTheme.colorScheme.error)
                }

                // Results, Charts, and Schedule Table (shown only after clicking Calculate)
                if (uiState.hasCalculated) {
                    // Results Summary Hero Card
                    Box(Modifier.bringIntoViewRequester(resultsRequester)) {
                        ResultSummaryCard(result = uiState.result)
                    }

                    // Breakdown Donut Chart
                    InvestmentBreakdownChart(result = uiState.result)

                    // Asset Growth Stacked Bar Chart
                    GrowthBarChart(result = uiState.result)

                    // Annual Schedule Table
                    ScheduleTable(schedule = uiState.result.schedule)
                }
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
fun InvestmentCalculatorScreenPreview() {
    InvestmentCalculatorScreen()
}
