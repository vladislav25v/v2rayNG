package com.v2ray.ang.ui

import android.graphics.Typeface
import android.net.VpnService
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.v2ray.ang.R
import com.v2ray.ang.databinding.ActivityDiagnosticsBinding
import com.v2ray.ang.extension.toast
import com.v2ray.ang.viewmodel.DiagnosticsCheckItem
import com.v2ray.ang.viewmodel.DiagnosticsCheckState
import com.v2ray.ang.viewmodel.DiagnosticsScreenEffect
import com.v2ray.ang.viewmodel.DiagnosticsScreenState
import com.v2ray.ang.viewmodel.DiagnosticsViewModel
import kotlinx.coroutines.launch

class DiagnosticsActivity : BaseActivity() {
    private val binding by lazy { ActivityDiagnosticsBinding.inflate(layoutInflater) }
    private val viewModel: DiagnosticsViewModel by viewModels()

    private val requestVpnPermission = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == RESULT_OK) {
            viewModel.onVpnPermissionGranted()
        } else {
            viewModel.onVpnPermissionDenied()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentViewWithToolbar(binding.root, showHomeAsUp = true, title = getString(R.string.diagnostics_title))

        binding.btnCheckConnection.setOnClickListener {
            viewModel.onCheckRequested()
        }
        binding.btnCopyReport.setOnClickListener {
            if (viewModel.copyLatestReportToClipboard()) {
                toast(R.string.diagnostics_toast_report_copied)
            } else {
                toast(R.string.diagnostics_copy_unavailable)
            }
        }
        binding.btnSendReport.setOnClickListener {
            lifecycleScope.launch {
                val result = viewModel.sendLatestReportToBackend()
                when {
                    result.success -> toast(R.string.diagnostics_toast_report_sent)
                    result.attempted -> toast(R.string.diagnostics_toast_report_queued)
                    else -> toast(R.string.diagnostics_send_unavailable)
                }
            }
        }

        viewModel.uiState.observe(this, ::renderState)
        viewModel.effect.observe(this) { effect ->
            when (effect) {
                DiagnosticsScreenEffect.RequestVpnPermission -> {
                    val intent = VpnService.prepare(this)
                    if (intent == null) {
                        viewModel.onVpnPermissionGranted()
                    } else {
                        requestVpnPermission.launch(intent)
                    }
                    viewModel.consumeEffect()
                }

                null -> Unit
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refresh()
    }

    private fun renderState(state: DiagnosticsScreenState) {
        binding.tvDiagnosticsSummary.text = state.summaryText
        binding.tvDiagnosticsStage.text = state.stageText
        binding.tvDiagnosticsStage.visibility = if (state.stageText.isNullOrBlank()) View.GONE else View.VISIBLE
        binding.btnCheckConnection.isEnabled = !state.isRunning
        binding.btnCopyReport.isEnabled = state.canCopyReport && !state.isRunning
        binding.btnSendReport.isEnabled = state.canSendReport && !state.isRunning

        if (state.isRunning) {
            showLoading()
        } else {
            hideLoading()
        }

        renderChecks(state.checks)
    }

    private fun renderChecks(checks: List<DiagnosticsCheckItem>) {
        binding.layoutDiagnosticsChecks.removeAllViews()
        checks.forEachIndexed { index, item ->
            binding.layoutDiagnosticsChecks.addView(createCheckView(item))
            if (index < checks.lastIndex) {
                binding.layoutDiagnosticsChecks.addView(createSpacer())
            }
        }
    }

    private fun createCheckView(item: DiagnosticsCheckItem): View {
        val context = this
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
            background = ContextCompat.getDrawable(context, R.drawable.tv_focusable_item_bg)

            addView(TextView(context).apply {
                text = item.title
                setTypeface(typeface, Typeface.BOLD)
                textSize = 16f
            })

            addView(TextView(context).apply {
                text = item.primaryText
                textSize = 15f
                setPadding(0, dp(4), 0, 0)
                setTextColor(
                    ContextCompat.getColor(
                        context,
                        when (item.state) {
                            DiagnosticsCheckState.SUCCESS -> android.R.color.holo_green_dark
                            DiagnosticsCheckState.FAILED -> android.R.color.holo_red_dark
                            DiagnosticsCheckState.IDLE -> android.R.color.darker_gray
                        }
                    )
                )
            })

            if (!item.detailText.isNullOrBlank()) {
                addView(TextView(context).apply {
                    text = item.detailText
                    textSize = 13f
                    setPadding(0, dp(4), 0, 0)
                    setTextColor(ContextCompat.getColor(context, android.R.color.darker_gray))
                })
            }
        }
    }

    private fun createSpacer(): View {
        return View(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(8)
            )
        }
    }

    private fun dp(value: Int): Int {
        return (value * resources.displayMetrics.density).toInt()
    }
}
