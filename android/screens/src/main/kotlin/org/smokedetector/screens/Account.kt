package org.smokedetector.screens

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import org.smokedetector.core.logging.ProductType

// The shapes of `api/openapi.yaml` the screens of slice 1 work with. Members the contract may add later are ignored
// when an answer is read (the decoder of the implementation is lenient about unknown members).

/** `Locale` of the contract: the language of the account (FR-I18N-01). */
@Serializable
public enum class Language {
    @SerialName("de") De,
    @SerialName("en") En,
}

/** `GoalMode` of the contract. */
@Serializable
public enum class GoalMode {
    @SerialName("reduce") Reduce,
    @SerialName("quit") Quit,
}

/** `TaperSpeed` of the contract. */
@Serializable
public enum class TaperSpeed {
    @SerialName("gentle") Gentle,
    @SerialName("normal") Normal,
    @SerialName("fast") Fast,
}

/** `Me` of the contract (`GET /me`, the answer of `PUT /me/plan`). */
@Serializable
public data class Me(
    val id: String,
    val email: String,
    val displayName: String,
    val avatar: String,
    val locale: Language,
    val timeZone: String,
    val onboardingComplete: Boolean,
    val plan: CurrentPlan? = null,
) {
    /** Without the address, the name and the plan's numbers (NFR-06): an account that is printed tells none of them. */
    override fun toString(): String = "Me(locale=$locale, onboardingComplete=$onboardingComplete, plan=${plan != null})"
}

/** `CurrentPlan` of the contract. */
@Serializable
public data class CurrentPlan(
    val goalMode: GoalMode,
    val target: Int,
    val taperSpeed: TaperSpeed,
    val defaultProduct: ProductType,
    val startDate: String,
    val lastSessionBefore: String? = null,
    val baseline: Double,
    val dailyLimit: Int,
    val pendingFrom: String? = null,
)

/** `PlanRequest` of the contract, as the onboarding sends it (`lastSessionBefore` is not asked yet, HLD §6.2). */
@Serializable
public data class PlanRequest(
    val startingBaseline: Int,
    val goalMode: GoalMode,
    val target: Int,
    val taperSpeed: TaperSpeed,
    val defaultProduct: ProductType,
)

/** The name of a product (`product_…`). */
public val ProductType.nameKey: StringKey
    get() = when (this) {
        ProductType.Cigarette -> StringKey.ProductCigarette
        ProductType.Rolled -> StringKey.ProductRolled
        ProductType.Cigar -> StringKey.ProductCigar
        ProductType.Pipe -> StringKey.ProductPipe
        ProductType.Shisha -> StringKey.ProductShisha
        ProductType.Vape -> StringKey.ProductVape
        ProductType.HeatedTobacco -> StringKey.ProductHeatedTobacco
        ProductType.Other -> StringKey.ProductOther
    }
