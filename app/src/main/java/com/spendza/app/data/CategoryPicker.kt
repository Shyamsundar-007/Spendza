package com.spendza.app.data

/** What the New expense / New income grid offers. The "+ Add" tile is drawn by the UI and is never a category. */
object CategoryPicker {
    /** "Add" and "+ Add" are reserved so a real category can never be mistaken for the Add tile. */
    fun isReservedName(name: String): Boolean = name.trim().removePrefix("+").trim().equals("Add", ignoreCase = true)

    /**
     * Categories of [kind] in display order: defaults keep their order, custom ones follow in creation order.
     * The default "Other" row stays in the database (it is the fallback when a category is deleted and may hold
     * old transactions) but is not offered for new entries; pass its id as [keepId] while editing a transaction that uses it.
     */
    fun options(all: List<CategoryEntity>, kind: TxType, keepId: Long? = null): List<CategoryEntity> =
        all.filter { it.kind == kind }
            .filter { !(it.isDefault && it.name == DefaultCategories.OTHER) || it.id == keepId }
            .sortedWith(compareBy({ it.sortOrder }, { it.id }))
}
