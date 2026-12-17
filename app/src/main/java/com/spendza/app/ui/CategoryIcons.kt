package com.spendza.app.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.CardGiftcard
import androidx.compose.material.icons.outlined.DirectionsCar
import androidx.compose.material.icons.outlined.Face
import androidx.compose.material.icons.outlined.FitnessCenter
import androidx.compose.material.icons.outlined.Flight
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LocalCafe
import androidx.compose.material.icons.outlined.LocalGasStation
import androidx.compose.material.icons.outlined.MedicalServices
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.Pets
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material.icons.outlined.Savings
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.ShoppingBag
import androidx.compose.material.icons.outlined.ShoppingCart
import androidx.compose.material.icons.outlined.Spa
import androidx.compose.material.icons.outlined.SportsEsports
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material.icons.outlined.Work
import androidx.compose.ui.graphics.vector.ImageVector

/** Category icons are stored by key so they survive backups and app updates. */
object CategoryIcons {
    val all: Map<String, ImageVector> = linkedMapOf(
        "restaurant" to Icons.Outlined.Restaurant,
        "cafe" to Icons.Outlined.LocalCafe,
        "cart" to Icons.Outlined.ShoppingCart,
        "bag" to Icons.Outlined.ShoppingBag,
        "car" to Icons.Outlined.DirectionsCar,
        "fuel" to Icons.Outlined.LocalGasStation,
        "movie" to Icons.Outlined.Movie,
        "games" to Icons.Outlined.SportsEsports,
        "receipt" to Icons.Outlined.ReceiptLong,
        "wifi" to Icons.Outlined.Wifi,
        "phone" to Icons.Outlined.PhoneAndroid,
        "medical" to Icons.Outlined.MedicalServices,
        "fitness" to Icons.Outlined.FitnessCenter,
        "school" to Icons.Outlined.School,
        "flight" to Icons.Outlined.Flight,
        "spa" to Icons.Outlined.Spa,
        "face" to Icons.Outlined.Face,
        "home" to Icons.Outlined.Home,
        "pets" to Icons.Outlined.Pets,
        "build" to Icons.Outlined.Build,
        "work" to Icons.Outlined.Work,
        "payments" to Icons.Outlined.Payments,
        "gift" to Icons.Outlined.CardGiftcard,
        "savings" to Icons.Outlined.Savings,
        "wallet" to Icons.Outlined.AccountBalanceWallet,
        "more" to Icons.Outlined.MoreHoriz,
    )

    fun get(key: String): ImageVector = all[key] ?: Icons.Outlined.MoreHoriz
}
