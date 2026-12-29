package com.example.domain.model

import com.example.data.local.entities.FarmerEntity
import com.example.data.local.entities.GodownEntity
import com.example.data.local.entities.LocationEntity
import com.example.data.local.entities.ProductEntity

data class BillDraftLineItem(
    val id: String,
    val product: ProductEntity,
    val bagCount: Int,
    val weightPerBagKg: Double,
    val grossWeightKg: Double,
    val tareWeightKg: Double,
    val netQuantityKg: Double,
    val ratePerKg: Double,
    val lineAmount: Double,
    val qualityGrade: String = "Grade A",
    val moisturePercent: String = ""
)

data class BillDraft(
    val editingBillUuid: String? = null,
    val editingBillNumber: String? = null,
    val procurementDateMillis: Long = System.currentTimeMillis(),
    val selectedFarmer: FarmerEntity? = null,
    val selectedLocation: LocationEntity? = null,
    val selectedGodown: GodownEntity? = null,
    val lines: List<BillDraftLineItem> = emptyList(),
    val membershipEnrolled: Boolean = false,
    val membershipPaymentMode: MembershipPaymentMode = MembershipPaymentMode.DEDUCT_FROM_PRODUCE,
    val membershipFeeInr: Double = 0.0,
    val remarks: String = "",
    val editReason: String = ""
) {
    val isEditMode: Boolean get() = !editingBillUuid.isNullOrBlank()
    val totalBags: Int get() = lines.sumOf { it.bagCount }
    val totalQuantityKg: Double get() = lines.sumOf { it.netQuantityKg }
    val procurementAmountInr: Double get() = lines.sumOf { it.lineAmount }
    val canDeductMembershipFromProduce: Boolean
        get() = procurementAmountInr >= membershipFeeInr
    val isMembershipCashMode: Boolean
        get() = membershipEnrolled && membershipPaymentMode == MembershipPaymentMode.CASH
    val appliedMembershipAmount: Double
        get() = if (membershipEnrolled && membershipPaymentMode == MembershipPaymentMode.DEDUCT_FROM_PRODUCE) {
            membershipFeeInr
        } else 0.0
    val hasInsufficientProduceForMembership: Boolean
        get() = membershipEnrolled &&
            membershipPaymentMode == MembershipPaymentMode.DEDUCT_FROM_PRODUCE &&
            procurementAmountInr < membershipFeeInr
    val grandTotalAmount: Double get() = (procurementAmountInr - appliedMembershipAmount).coerceAtLeast(0.0)
}
