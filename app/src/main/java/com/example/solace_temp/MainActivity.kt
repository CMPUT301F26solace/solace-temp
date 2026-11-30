/**
 * 
 * Purpose: This is the main entry point for the Solace Campsite application.
 * It sets up the Compose activity, navigation graph, and the bottom navigation bar.
 * 
 * Needs Change/Issues: 
 * - The navigation graph contains hardcoded routes which should ideally be extracted into a separate Navigation constants file or a type-safe navigation graph.
 * - The greeting logic and role switching logic are tightly coupled to the UI layer; could be moved to a ViewModel.
 */
package com.example.solace_temp

import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.solace_temp.data.FirestoreAppRepository
import com.example.solace_temp.ui.components.LocalReduceMotion
import com.example.solace_temp.ui.navigation.BottomNavItem
import com.example.solace_temp.ui.navigation.SolaceFloatingBottomBar
import com.example.solace_temp.ui.navigation.getBottomNavItemsForRole
import com.example.solace_temp.ui.screens.*
import com.example.solace_temp.ui.screens.AdminProfileDetailsScreen
import com.example.solace_temp.ui.theme.OwnerBackground
import com.example.solace_temp.ui.theme.Solace_tempTheme
import kotlinx.coroutines.delay
import com.example.solace_temp.ui.screens.EntrantNotificationsScreen
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.navigation.NavType
import androidx.navigation.navArgument
import com.example.solace_temp.models.UserRole
import com.example.solace_temp.util.SystemNotificationHelper
import com.example.solace_temp.validation.NotificationPreferenceRules

/**
 * Main entry point of the Solace application.
 * Extends [ComponentActivity] to host Jetpack Compose UI.
 */
class MainActivity : ComponentActivity() {

    /**
     * Called when the activity is starting.
     * Sets the content of the activity to the [SolaceCampsiteApp] composable.
     * 
     * @param savedInstanceState If the activity is being re-initialized after previously being shut down then this Bundle contains the data it most recently supplied.
     */
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            Solace_tempTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    SolaceCampsiteApp()
                }
            }
        }
    }
}

/**
 * The root composable function for the Solace Campsite application.
 * Contains the [Scaffold], bottom navigation bar, and [NavHost] for routing.
 * Manages shared state such as the [FirestoreAppRepository] and current user profile.
 */
@Composable
fun SolaceCampsiteApp() {
    val context = LocalContext.current
    val repository = remember { FirestoreAppRepository(context) }
    val profile by repository.currentProfile.collectAsState()
    val navController = rememberNavController()
    val navItems = getBottomNavItemsForRole(profile.role, profile.isAdmin)
    val scope = rememberCoroutineScope()

    val lotteries by repository.lotteries.collectAsState()
    val notifications by repository.notifications.collectAsState()
    val allMessages by repository.ownerEntrantMessages.collectAsState()

    val entrantNotifications = notifications.filter {
        it.recipientId.isBlank() || it.recipientId == profile.deviceId
    }
    val unseenCount = NotificationPreferenceRules.unreadBadgeCount(profile, entrantNotifications)
    val unreadMessageCount = computeUnreadMessageCount(allMessages, profile)

    // Request notification runtime permission on Android 13+ (API 33+)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        val permissionLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestPermission()
        ) { /* no-op */ }
        LaunchedEffect(Unit) {
            permissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    // Track posted notification IDs to prevent duplicate status-bar alerts
    var postedSystemNotificationIds by remember { mutableStateOf(setOf<String>()) }
    LaunchedEffect(entrantNotifications) {
        val newlyArrivedWins = NotificationPreferenceRules.systemAlertsToPost(
            profile,
            entrantNotifications,
            postedSystemNotificationIds
        )
        newlyArrivedWins.forEach { notif ->
            val delivered = SystemNotificationHelper.postNotification(context, notif)
            if (!delivered && notif.reservationConfirmationId.isNotBlank()) {
                android.widget.Toast.makeText(
                    context, "Phone alert unavailable. Your receipt is saved in Notifications.",
                    android.widget.Toast.LENGTH_LONG
                ).show()
            }
        }
        // Skipped notifications are also marked handled so opting back in doesn't post old alerts
        postedSystemNotificationIds = postedSystemNotificationIds + entrantNotifications.map { it.id }
    }

    // Automatically check and trigger expired lottery draws on launch/session start, when lotteries update, and periodically
    LaunchedEffect(lotteries) {
        repository.triggerExpiredLotteryDraws()
    }
    LaunchedEffect(Unit) {
        while (true) {
            delay(10_000L)
            repository.triggerExpiredLotteryDraws()
        }
    }

    // Automatically jump to the first tab of the new role when switching roles, and guard against unauthorized Admin role when !isAdmin
    var previousRoleState by remember { mutableStateOf<Pair<UserRole, Boolean>?>(null) }
    LaunchedEffect(profile.role, profile.isAdmin) {
        if (!profile.isAdmin && profile.role == UserRole.ADMIN) {
            repository.switchRole(UserRole.ENTRANT)
        } else {
            val currentRoleState = profile.role to profile.isAdmin
            if (previousRoleState != null && previousRoleState != currentRoleState) {
                navController.navigate(navItems.first().route) {
                    popUpTo(0)
                }
            }
            previousRoleState = currentRoleState
        }
    }

    val reduceMotion = remember(context) {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            ) == 0f
        }.getOrDefault(false)
    }

    CompositionLocalProvider(LocalReduceMotion provides reduceMotion) {
        Scaffold(
            containerColor = OwnerBackground,
            bottomBar = {
                val navBackStackEntry by navController.currentBackStackEntryAsState()
                val currentRoute = navBackStackEntry?.destination?.route
                val hideBottomBar = currentRoute?.startsWith("chat/") == true

                if (!hideBottomBar) {
                    val selectedNavItem = navItems.find { it.route == currentRoute }
                        ?: when {
                            currentRoute == "policy_and_guidelines" ->
                                navItems.find { it == BottomNavItem.ProfileTab } ?: navItems.first()
                            currentRoute?.startsWith("profile_details") == true ->
                                navItems.find { it == BottomNavItem.AdminProfiles } ?: navItems.first()
                            currentRoute?.startsWith("campsite_reservation") == true ->
                                navItems.find { it == BottomNavItem.EntrantNotifications } ?: navItems.first()
                            currentRoute?.startsWith("lottery") == true ||
                                currentRoute?.startsWith("owner_waitlist") == true ||
                                currentRoute == AppScreen.OwnerSentNotifications.route ->
                                navItems.find { it == BottomNavItem.OwnerLottery } ?: navItems.first()
                            currentRoute?.startsWith("owner_reservations") == true ->
                                navItems.find { it == BottomNavItem.OwnerCampsites } ?: navItems.first()
                            currentRoute?.startsWith("entrant_lottery_details") == true -> navItems.find {
                                it == BottomNavItem.EntrantNotifications } ?: navItems.first()
                            else -> navItems.first()
                        }

                    SolaceFloatingBottomBar(
                        navItems = navItems,
                        selectedItem = selectedNavItem,
                        unseenNotificationCount = unseenCount,
                        unreadMessageCount = unreadMessageCount,
                        onSelectItem = { item ->
                            if (currentRoute == item.route) return@SolaceFloatingBottomBar

                            val firstRoute = navItems.first().route
                            val shouldPopToRoot = item == selectedNavItem || item == navItems.first()
                            if (shouldPopToRoot && navController.popBackStack(item.route, inclusive = false)) {
                                return@SolaceFloatingBottomBar
                            }

                            val hasFirstInBackStack =
                                runCatching { navController.getBackStackEntry(firstRoute) }.isSuccess
                            navController.navigate(item.route) {
                                if (hasFirstInBackStack) {
                                    popUpTo(firstRoute) {
                                        saveState = true
                                    }
                                } else {
                                    popUpTo(navController.graph.findStartDestination().id) {
                                        saveState = true
                                    }
                                }
                                launchSingleTop = true
                                restoreState = (item != navItems.first() && item != selectedNavItem)
                            }
                        }
                    )
                }
            }
        ) { innerPadding ->
        Box(modifier = Modifier.fillMaxSize()) {
            NavHost(
                navController = navController,
                startDestination = BottomNavItem.EntrantHome.route,
                modifier = Modifier.padding(innerPadding)
            ) {
                // ENTRANT ROUTES
                composable(BottomNavItem.EntrantHome.route) {
                    CampsiteListScreen(
                        title = "Explore Alberta Campsites",
                        repository = repository,
                        onSelectCampsite = { id -> navController.navigate("campsite_details/$id") }
                    )
                }
                composable(BottomNavItem.EntrantQrScan.route) {
                    QrScanScreen(
                        repository = repository,
                        onOpenCampsite = { id -> navController.navigate("campsite_details/$id") }
                    )
                }

                // SHARED DIRECT MESSAGING ROUTES (Owners & Entrants)
                composable(BottomNavItem.Messages.route) {
                    MessagesListScreen(
                        repository = repository,
                        onOpenChat = { ownerId, entrantId, campsiteId ->
                            navController.navigate(
                                AppScreen.Chat.createRoute(
                                    ownerId = ownerId,
                                    entrantId = entrantId,
                                    campsiteId = campsiteId
                                )
                            )
                        }
                    )
                }
                composable(
                    route = AppScreen.Chat.route,
                    arguments = listOf(
                        navArgument("ownerId") { type = NavType.StringType },
                        navArgument("entrantId") { type = NavType.StringType },
                        navArgument("campsiteId") {
                            type = NavType.StringType
                            nullable = true
                            defaultValue = null
                        },
                        navArgument("reservationId") {
                            type = NavType.StringType
                            nullable = true
                            defaultValue = null
                        }
                    )
                ) { backStackEntry ->
                    val ownerId = backStackEntry.arguments?.getString("ownerId").orEmpty()
                    val entrantId = backStackEntry.arguments?.getString("entrantId").orEmpty()
                    val campsiteId = backStackEntry.arguments?.getString("campsiteId")
                    val reservationId = backStackEntry.arguments?.getString("reservationId")
                    ChatScreen(
                        ownerId = ownerId,
                        entrantId = entrantId,
                        campsiteId = campsiteId,
                        reservationId = reservationId,
                        repository = repository,
                        onBack = { navController.popBackStack() }
                    )
                }

                // Lottery Notifications & Invitations
                composable(BottomNavItem.EntrantNotifications.route) {
                    EntrantNotificationsScreen(
                        repository = repository,
                        onAcceptReservation = { campsiteId, notificationId ->
                            val matchingLottery = lotteries.firstOrNull { lot ->
                                (notificationId.startsWith("notif-${lot.id}-") || campsiteId in lot.campsiteIds) &&
                                        profile.deviceId in lot.invitedWinnerIds
                            } ?: lotteries.firstOrNull { campsiteId in it.campsiteIds }

                            if (matchingLottery != null) {
                                navController.navigate("entrant_lottery_details/${matchingLottery.id}")
                            } else {
                                navController.navigate("campsite_details/$campsiteId")
                            }
                        },
                        onDeclineReservation = { notificationId, campsiteId ->
                            scope.launch {
                                repository.declineLotteryInvitation(notificationId, campsiteId)
                            }
                        }
                    )
                }

                // Campsite Reservation Destination
                composable(
                    route = AppScreen.CampsiteReservation.route,
                    arguments = listOf(
                        navArgument("campsiteId") { type = NavType.StringType },
                        navArgument("notificationId") { type = NavType.StringType }
                    )
                ) { backStackEntry ->
                    val campsiteId = backStackEntry.arguments?.getString("campsiteId") ?: ""
                    val notificationId = backStackEntry.arguments?.getString("notificationId") ?: ""
                    val campsites by repository.campsites.collectAsState()
                    val targetCampsite = campsites.find { it.id == campsiteId }

                    CampsiteReservationScreen(
                        campsiteId = campsiteId,
                        notificationId = notificationId,
                        rulesAndPolicy = targetCampsite?.rulesAndPolicy.orEmpty(),
                        repository = repository,
                        onReservationConfirmed = { startDate, endDate, onError ->
                            scope.launch {
                                val success = repository.createReservation(
                                    campsiteId = campsiteId,
                                    notificationId = notificationId,
                                    startDate = startDate,
                                    endDate = endDate,
                                    agreedToRules = true
                                )
                                if (success) {
                                    navController.popBackStack()
                                } else {
                                    onError("Could not save the booking and confirmation. Check your connection and selected dates, then retry.")
                                }
                            }
                        },
                        onBack = {
                            navController.popBackStack()
                        }
                    )
                }

                composable(AppScreen.EntrantReservations.route) {
                    EntrantReservationsScreen(
                        repository = repository,
                        onBack = { navController.popBackStack() }
                    )
                }

                // CAMPSITE OWNER ROUTES
                composable(BottomNavItem.OwnerCampsites.route) {
                    OwnerCampsitesScreen(
                        repository = repository,
                        onSelectCampsite = { id -> navController.navigate("campsite_details/$id") },
                        onCreateNew = { navController.navigate(BottomNavItem.OwnerCreate.route) },
                        onOpenCalendar = { navController.navigate(AppScreen.OwnerCalendar.route) },
                        onOpenReservations = { navController.navigate(AppScreen.OwnerReservations.createRoute()) }
                    )
                }
                composable(BottomNavItem.OwnerCreate.route) {
                    CreateCampsiteScreen(
                        repository = repository,
                        onCreated = { id -> navController.navigate("campsite_details/$id") }
                    )
                }
                composable(BottomNavItem.OwnerLottery.route) {
                    OwnerLotteriesScreen(
                        repository = repository,
                        onSelectLottery = { lotteryId -> navController.navigate("lottery_details/$lotteryId") },
                        onOpenCalendar = { navController.navigate(AppScreen.OwnerCalendar.route) },
                        onOpenReservations = { navController.navigate(AppScreen.OwnerReservations.createRoute()) },
                        onOpenSentNotifications = { navController.navigate(AppScreen.OwnerSentNotifications.route) }
                    )
                }
                composable(AppScreen.OwnerSentNotifications.route) {
                    OwnerSentNotificationsScreen(
                        repository = repository,
                        onBack = { navController.popBackStack() }
                    )
                }
                composable("lottery_details/{lotteryId}") { backStackEntry ->
                    val lotteryId = backStackEntry.arguments?.getString("lotteryId") ?: ""
                    LotteryDetailsScreen(
                        lotteryId = lotteryId,
                        repository = repository,
                        onBack = { navController.popBackStack() },
                        onSelectCampsite = { campsiteId -> navController.navigate("campsite_details/$campsiteId") },
                        onViewWaitlist = { id -> navController.navigate("owner_waitlist/$id") }
                    )
                }
                composable("owner_waitlist/{lotteryId}") { backStackEntry ->
                    OwnerWaitlistScreen(
                        lotteryId = backStackEntry.arguments?.getString("lotteryId") ?: "",
                        repository = repository,
                        onBack = { navController.popBackStack() }
                    )
                }

                composable(
                    route = AppScreen.OwnerReservations.route,
                    arguments = listOf(
                        navArgument("campsiteId") {
                            type = NavType.StringType
                            nullable = true
                            defaultValue = null
                        }
                    )
                ) { backStackEntry ->
                    val campsiteId = backStackEntry.arguments?.getString("campsiteId")
                    OwnerReservationsScreen(
                        repository = repository,
                        initialCampsiteId = campsiteId,
                        onMessageEntrant = { ownerId, entrantId, targetCampsiteId, reservationId ->
                            navController.navigate(
                                AppScreen.Chat.createRoute(
                                    ownerId = ownerId,
                                    entrantId = entrantId,
                                    campsiteId = targetCampsiteId,
                                    reservationId = reservationId
                                )
                            )
                        },
                        onBack = { navController.popBackStack() }
                    )
                }
                composable(AppScreen.OwnerCalendar.route) {
                    OwnerCalendarScreen(
                        repository = repository,
                        onBack = { navController.popBackStack() }
                    )
                }

                // ADMIN ROUTES
                composable(BottomNavItem.AdminCampsites.route) {
                    AdminCampsitesScreen(
                        repository = repository,
                        onSelectCampsite = { id -> navController.navigate("campsite_details/$id") }
                    )
                }
                composable(BottomNavItem.AdminProfiles.route) {
                    AdminProfilesScreen(
                        repository = repository,
                        onSelectProfile = { deviceId ->
                            // In the future, this will navigate to the detailed profile moderation view
                            navController.navigate("profile_details/$deviceId")
                        }
                    )
                }
                composable("profile_details/{deviceId}") { backStackEntry ->
                    val deviceId = backStackEntry.arguments?.getString("deviceId") ?: ""
                    AdminProfileDetailsScreen(
                        deviceId = deviceId,
                        repository = repository,
                        onBack = { navController.popBackStack() }
                    )
                }
                composable(BottomNavItem.AdminLogs.route) {
                    AdminLogsTabScreen(
                        repository = repository,
                        onBack = { navController.popBackStack() }
                    )
                }

                // SHARED PROFILE & CAMPSITE DETAILS ROUTES
                composable("policy_and_guidelines") {
                    PolicyAndGuidelinesScreen(
                        onBack = { navController.popBackStack() }
                    )
                }
                composable("campsite_details/{campsiteId}") { backStackEntry ->
                    val campsiteId = backStackEntry.arguments?.getString("campsiteId") ?: ""
                    CampsiteDetailsScreen(
                        campsiteId = campsiteId,
                        repository = repository,
                        onBack = { navController.popBackStack() },
                        onSelectLottery = { lotteryId ->
                            if (profile.role == UserRole.ENTRANT) {
                                navController.navigate("entrant_lottery_details/$lotteryId")
                            } else {
                                navController.navigate("lottery_details/$lotteryId")
                            }
                        },
                        onOpenReservations = { targetCampsiteId ->
                            navController.navigate(AppScreen.OwnerReservations.createRoute(targetCampsiteId))
                        },
                        onMessageOwner = { ownerId, entrantId, targetCampsiteId ->
                            navController.navigate(
                                AppScreen.Chat.createRoute(
                                    ownerId = ownerId,
                                    entrantId = entrantId,
                                    campsiteId = targetCampsiteId
                                )
                            )
                        }
                    )
                }
                composable("entrant_lottery_details/{lotteryId}") { backStackEntry ->
                    val lotteryId = backStackEntry.arguments?.getString("lotteryId") ?: ""
                    EntrantLotteryPlaceholderScreen(
                        lotteryId = lotteryId,
                        repository = repository,
                        onBack = { navController.popBackStack() }
                    )
                }

                composable(BottomNavItem.ProfileTab.route) {
                    ProfileAndRoleScreen(
                        repository = repository,
                        onNavigateToPolicy = { navController.navigate("policy_and_guidelines") },
                        onNavigateToReservations = { navController.navigate(AppScreen.EntrantReservations.route) },
                        onProfileDeleted = {
                            postedSystemNotificationIds = emptySet()
                            navController.navigate(BottomNavItem.EntrantHome.route) {
                                popUpTo(0) { inclusive = true }
                                launchSingleTop = true
                            }
                        }
                    )
                }
            }

            // Dynamic Floating Greeting Overlay
            var showGreeting by remember { mutableStateOf(false) }

            LaunchedEffect(profile.name) {
                if (profile.name.isNotBlank()) {
                    showGreeting = true
                    delay(10000)
                    showGreeting = false
                }
            }

            AnimatedVisibility(
                visible = showGreeting,
                enter = slideInVertically(
                    initialOffsetY = { -it },
                    animationSpec = tween(600)
                ) + fadeIn(tween(600)),
                exit = slideOutVertically(
                    targetOffsetY = { -it },
                    animationSpec = tween(600)
                ) + fadeOut(tween(600)),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(horizontal = 16.dp, vertical = 48.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shadowElevation = 12.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    val greeting = if (profile.name.isBlank() || profile.name == "New Explorer") {
                        "Welcome to Solace Campsite \uD83C\uDFD5\uFE0F"
                    } else {
                        "Welcome back, ${profile.name} \uD83D\uDC4B"
                    }
                    Text(
                        text = greeting,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(16.dp),
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
        }
    }
}