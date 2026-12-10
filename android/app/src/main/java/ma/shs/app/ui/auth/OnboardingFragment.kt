package ma.shs.app.ui.auth

import android.os.Bundle
import android.view.View
import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.core.content.ContextCompat
import androidx.core.os.bundleOf
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import ma.shs.app.R
import ma.shs.app.databinding.FragmentOnboardingBinding

/**
 * Découverte 1, 2 et 3 (S1-09). Un seul écran ; l'argument "page" (0, 1 ou 2) choisit le contenu.
 * Continuer ouvre la page suivante ; la 3e page ouvre l'inscription. Retour système = page précédente.
 */
class OnboardingFragment : Fragment(R.layout.fragment_onboarding) {

    private data class Page(
        @StringRes val eyebrow: Int,
        @StringRes val title: Int,
        @StringRes val body: Int,
        @DrawableRes val photo: Int,
        @ColorRes val eyebrowColor: Int,
        @StringRes val cta: Int
    )

    private var _binding: FragmentOnboardingBinding? = null
    private val binding get() = _binding!!

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        _binding = FragmentOnboardingBinding.bind(view)

        val index = (arguments?.getInt(ARG_PAGE, 0) ?: 0).coerceIn(0, PAGES.lastIndex)
        val page = PAGES[index]

        binding.ivPhoto.setImageResource(page.photo)
        binding.tvEyebrow.setText(page.eyebrow)
        binding.tvEyebrow.setTextColor(ContextCompat.getColor(requireContext(), page.eyebrowColor))
        binding.ivEyebrowIcon.isVisible = index == INDEX_COPILOT
        binding.tvTitle.setText(page.title)
        binding.tvBody.setText(page.body)
        binding.btnNext.setText(page.cta)

        binding.cardPlace.isVisible = index == 0
        binding.cardVerified.isVisible = index == 1
        binding.cardCopilot.isVisible = index == INDEX_COPILOT

        renderDots(index)

        binding.btnNext.setOnClickListener {
            if (index < PAGES.lastIndex) {
                findNavController().navigate(R.id.action_onboarding_next, bundleOf(ARG_PAGE to index + 1))
            } else {
                findNavController().navigate(R.id.action_onboarding_to_signup)
            }
        }
        binding.btnSkip.setOnClickListener {
            findNavController().navigate(R.id.action_onboarding_to_signup)
        }
        binding.btnHaveAccount.setOnClickListener {
            findNavController().navigate(R.id.action_onboarding_to_login)
        }
    }

    private fun renderDots(index: Int) {
        val dots = listOf(binding.dot1, binding.dot2, binding.dot3)
        val small = resources.getDimensionPixelSize(R.dimen.auth_dot_size)
        val wide = resources.getDimensionPixelSize(R.dimen.auth_dot_active_width)
        dots.forEachIndexed { i, dot ->
            val active = i == index
            dot.setBackgroundResource(if (active) R.drawable.bg_auth_dot_active else R.drawable.bg_auth_dot_inactive)
            dot.layoutParams = dot.layoutParams.apply { width = if (active) wide else small }
        }
        binding.llDots.contentDescription = getString(R.string.auth_onb_page_of, index + 1, PAGES.size)
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }

    companion object {
        const val ARG_PAGE = "page"
        private const val INDEX_COPILOT = 2

        private val PAGES = listOf(
            Page(
                R.string.auth_onb1_eyebrow, R.string.auth_onb1_title, R.string.auth_onb1_body,
                R.drawable.img_onboarding_1, R.color.shs_teal, R.string.auth_onb_next
            ),
            Page(
                R.string.auth_onb2_eyebrow, R.string.auth_onb2_title, R.string.auth_onb2_body,
                R.drawable.img_onboarding_2, R.color.shs_teal, R.string.auth_onb_next
            ),
            Page(
                R.string.auth_onb3_eyebrow, R.string.auth_onb3_title, R.string.auth_onb3_body,
                R.drawable.img_onboarding_3, R.color.shs_copilot_start, R.string.auth_onb_start
            )
        )
    }
}
