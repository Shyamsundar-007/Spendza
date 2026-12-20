package com.spendza.app.data

object DefaultCategories {
    const val OTHER = "Other"
    const val INCOME = "Income"
    /** Name used by versions before this change; migrated to [INCOME] in place. */
    const val LEGACY_INCOME = "Regular Income"

    private fun e(name: String, icon: String, color: Long, order: Int) =
        CategoryEntity(name = name, iconKey = icon, color = color, kind = TxType.EXPENSE, isDefault = true, sortOrder = order)

    private fun i(name: String, icon: String, color: Long, order: Int) =
        CategoryEntity(name = name, iconKey = icon, color = color, kind = TxType.INCOME, isDefault = true, sortOrder = order)

    fun build(): List<CategoryEntity> = listOf(
        e("Food", "restaurant", 0xFFC4623CL, 0),
        e("Groceries", "cart", 0xFF6B8E4EL, 1),
        e("Shopping", "bag", 0xFF8C5B6EL, 2),
        e("Transport", "car", 0xFF5B7B8CL, 3),
        e("Entertainment", "movie", 0xFF7A6A9AL, 4),
        e("Bills", "receipt", 0xFFB8892EL, 5),
        e("Health", "medical", 0xFFB5524AL, 6),
        e("Education", "school", 0xFF4A6670L, 7),
        e("Travel", "flight", 0xFF2F7D6BL, 8),
        e("Personal Care", "spa", 0xFFC48A7AL, 9),
        e(OTHER, "more", 0xFF8A8F87L, 10),
        i(INCOME, "payments", 0xFF1F4D3AL, 0),
        i("Gift", "gift", 0xFFB8892EL, 1),
        i("Pocket Money", "savings", 0xFF6B8E4EL, 2),
    )

    val palette: List<Long> = listOf(
        0xFF1F4D3AL, 0xFF2F7D6BL, 0xFF6B8E4EL, 0xFF8FA595L,
        0xFFB8892EL, 0xFF9A8C5BL, 0xFFC4623CL, 0xFFB5524AL,
        0xFFC48A7AL, 0xFF8C5B6EL, 0xFF7A6A9AL, 0xFF5B7B8CL,
        0xFF4A6670L, 0xFF8A8F87L, 0xFF3C3F3DL, 0xFFA3563AL,
    )
}

/** Renames the old default income category inside restored backups, keeping ids so transactions stay linked. */
object LegacyNames {
    fun normalize(cats: List<CategoryEntity>): List<CategoryEntity> {
        val legacy = cats.firstOrNull { it.isDefault && it.kind == TxType.INCOME && it.name == DefaultCategories.LEGACY_INCOME } ?: return cats
        return cats.map { c ->
            when {
                c.id == legacy.id -> c.copy(name = DefaultCategories.INCOME)
                !c.isDefault && c.kind == TxType.INCOME && c.name.equals(DefaultCategories.INCOME, ignoreCase = true) ->
                    c.copy(name = "Income (" + c.id + ")")
                else -> c
            }
        }
    }
}
