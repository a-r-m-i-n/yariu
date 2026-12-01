package io.github.a_r_m_i_n.yariu.ui.theme

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MotionScheme

/** M3 Expressive springs for app transitions. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
object Motion {
    private val scheme = MotionScheme.expressive()

    /** Size, position, shape: the expressive spatial springs, which overshoot a little. */
    fun <T> spatial(): FiniteAnimationSpec<T> = scheme.defaultSpatialSpec()

    /** Colour and opacity: the effects springs, which don't overshoot. */
    fun <T> effects(): FiniteAnimationSpec<T> = scheme.defaultEffectsSpec()
    fun <T> fastEffects(): FiniteAnimationSpec<T> = scheme.fastEffectsSpec()
}
