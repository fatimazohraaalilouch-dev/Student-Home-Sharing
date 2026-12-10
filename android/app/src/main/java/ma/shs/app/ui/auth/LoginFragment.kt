package ma.shs.app.ui.auth

import android.os.Bundle
import android.view.View
import android.view.inputmethod.EditorInfo
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import dagger.hilt.android.AndroidEntryPoint
import ma.shs.app.R
import ma.shs.app.common.toText
import ma.shs.app.databinding.FragmentLoginBinding
import ma.shs.app.ui.common.collectWhenStarted

/**
 * Connexion (S1-09), trois variantes : par défaut, identifiants invalides, session expirée.
 * Arguments de navigation : sessionExpired (boolean) et email (texte, optionnel, pour le pré-remplir).
 */
@AndroidEntryPoint
class LoginFragment : Fragment(R.layout.fragment_login) {

    private val viewModel: LoginViewModel by viewModels()
    private var _binding: FragmentLoginBinding? = null
    private val binding get() = _binding!!

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        _binding = FragmentLoginBinding.bind(view)

        val sessionExpired = arguments?.getBoolean(ARG_SESSION_EXPIRED, false) ?: false
        viewModel.start(sessionExpired)
        if (savedInstanceState == null) {
            arguments?.getString(ARG_EMAIL)?.let { binding.etEmail.setText(it) }
            if (sessionExpired) binding.etPassword.requestFocus()
        }

        binding.btnBack.setOnClickListener { findNavController().navigateUp() }
        binding.btnForgot.setOnClickListener { findNavController().navigate(R.id.action_login_to_password) }
        binding.btnCreate.setOnClickListener { findNavController().navigate(R.id.action_login_to_signup) }
        binding.btnSubmit.setOnClickListener { submit() }
        binding.etPassword.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                submit()
                true
            } else {
                false
            }
        }
        binding.etEmail.doAfterTextChanged { viewModel.onFieldEdited() }
        binding.etPassword.doAfterTextChanged { viewModel.onFieldEdited() }

        collectWhenStarted(viewModel.state) { render(it) }
        collectWhenStarted(viewModel.events) { event ->
            if (event == LoginEvent.LoggedIn) {
                findNavController().navigate(R.id.action_login_to_home)
            }
        }
    }

    private fun submit() {
        viewModel.submit(
            email = binding.etEmail.text?.toString().orEmpty(),
            password = binding.etPassword.text?.toString().orEmpty()
        )
    }

    private fun render(s: LoginUiState) {
        binding.tvTag.setText(if (s.reconnect) R.string.auth_login_tag_expired else R.string.auth_login_tag)
        binding.tvTitle.setText(if (s.reconnect) R.string.auth_login_title_expired else R.string.auth_login_title)
        binding.tvSubtitle.setText(
            if (s.reconnect) R.string.auth_login_subtitle_expired else R.string.auth_login_subtitle
        )
        binding.etPassword.setHint(
            if (s.reconnect) R.string.auth_login_password_hint_expired else R.string.auth_login_password_hint
        )

        binding.tilEmail.error = if (s.emailError) getString(R.string.auth_login_error_email) else null
        binding.tilPassword.error = if (s.passwordError) getString(R.string.auth_login_error_password) else null

        renderBanner(s)

        binding.btnSubmit.isEnabled = !s.loading
        binding.btnSubmit.setText(
            when {
                s.loading -> R.string.auth_login_loading
                s.banner == LoginBanner.INVALID_CREDENTIALS || s.banner == LoginBanner.OTHER_ERROR ->
                    R.string.auth_login_submit_retry
                s.reconnect -> R.string.auth_login_submit_expired
                else -> R.string.auth_login_submit
            }
        )
    }

    private fun renderBanner(s: LoginUiState) {
        val warn = s.banner == LoginBanner.SESSION_EXPIRED
        binding.banner.isVisible = s.banner != LoginBanner.NONE
        if (s.banner == LoginBanner.NONE) return

        val textColor = ContextCompat.getColor(
            requireContext(),
            if (warn) R.color.shs_badge_warn_text else R.color.shs_badge_danger_text
        )
        binding.banner.setBackgroundResource(
            if (warn) R.drawable.bg_auth_banner_warn else R.drawable.bg_auth_banner_danger
        )
        binding.ivBannerIcon.setImageResource(if (warn) R.drawable.ic_schedule else R.drawable.ic_error_outline)
        binding.ivBannerIcon.setColorFilter(textColor)
        binding.tvBannerTitle.setTextColor(textColor)
        binding.tvBannerBody.setTextColor(textColor)

        when (s.banner) {
            LoginBanner.SESSION_EXPIRED -> {
                binding.tvBannerTitle.setText(R.string.auth_login_expired_title)
                binding.tvBannerBody.setText(R.string.auth_login_expired_body)
            }
            LoginBanner.INVALID_CREDENTIALS -> {
                binding.tvBannerTitle.setText(R.string.auth_login_error_title)
                binding.tvBannerBody.setText(R.string.auth_login_error_invalid)
            }
            else -> {
                binding.tvBannerTitle.setText(R.string.auth_login_error_title)
                binding.tvBannerBody.text = s.error?.toText(requireContext()).orEmpty()
            }
        }
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }

    companion object {
        const val ARG_SESSION_EXPIRED = "sessionExpired"
        const val ARG_EMAIL = "email"
    }
}
