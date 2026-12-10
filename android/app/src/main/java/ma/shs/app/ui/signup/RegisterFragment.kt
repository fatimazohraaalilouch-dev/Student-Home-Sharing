package ma.shs.app.ui.signup

import android.os.Bundle
import android.view.View
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import androidx.navigation.navGraphViewModels
import com.google.android.material.snackbar.Snackbar
import dagger.hilt.android.AndroidEntryPoint
import ma.shs.app.R
import ma.shs.app.common.toText
import ma.shs.app.databinding.FragmentRegisterBinding
import ma.shs.app.ui.common.collectWhenStarted

@AndroidEntryPoint
class RegisterFragment : Fragment(R.layout.fragment_register) {

    private val viewModel: SignupViewModel by navGraphViewModels(R.id.nav_signup)
    private val registerViewModel: RegisterViewModel by viewModels()
    private var _binding: FragmentRegisterBinding? = null
    private val binding get() = _binding!!

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        _binding = FragmentRegisterBinding.bind(view)

        binding.btnBack.setOnClickListener { findNavController().navigateUp() }
        binding.btnLogin.setOnClickListener { findNavController().navigate(R.id.action_register_to_login) }
        binding.btnSubmit.setOnClickListener { submit() }

        binding.etName.doAfterTextChanged { binding.tilName.error = null }
        binding.etEmail.doAfterTextChanged { binding.tilEmail.error = null }
        binding.etPassword.doAfterTextChanged { binding.tilPassword.error = null }
        binding.cbTerms.setOnCheckedChangeListener { _, _ -> binding.tvTermsError.isVisible = false }

        collectWhenStarted(viewModel.errors) { render(it) }
        collectWhenStarted(registerViewModel.state) { renderServer(it) }
        collectWhenStarted(registerViewModel.events) { event ->
            when (event) {
                RegisterEvent.Registered -> findNavController().navigate(R.id.action_register_to_role)
                is RegisterEvent.ShowError ->
                    Snackbar.make(binding.root, event.error.toText(requireContext()), Snackbar.LENGTH_LONG).show()
            }
        }
    }

    private fun submit() {
        val form = RegisterForm(
            fullName = binding.etName.text?.toString().orEmpty(),
            email = binding.etEmail.text?.toString().orEmpty(),
            password = binding.etPassword.text?.toString().orEmpty(),
            phone = binding.etPhone.text?.toString().orEmpty().trim(),
            termsAccepted = binding.cbTerms.isChecked
        )
        if (viewModel.submit(form)) {
            registerViewModel.register(form)
        }
    }

    private fun render(errors: RegisterErrors) {
        binding.tilName.error = if (errors.fullName) getString(R.string.auth_signup_error_name) else null
        binding.tilEmail.error = if (errors.email) getString(R.string.auth_signup_error_email) else null
        binding.tilPassword.error = if (errors.password) getString(R.string.auth_signup_error_password) else null
        binding.tvTermsError.isVisible = errors.terms
        binding.tvSubtitle.setText(
            if (errors.hasAny) R.string.auth_signup_subtitle_errors else R.string.auth_signup_subtitle
        )
    }

    private fun renderServer(s: RegisterUiState) {
        binding.btnSubmit.isEnabled = !s.loading
        s.fieldErrors["fullName"]?.let { binding.tilName.error = it }
        s.fieldErrors["email"]?.let { binding.tilEmail.error = it }
        s.fieldErrors["password"]?.let { binding.tilPassword.error = it }
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }
}