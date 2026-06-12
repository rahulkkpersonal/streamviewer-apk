package com.example.streamsharehost

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.NavDisplay
import com.example.streamsharehost.ui.HomeScreen
import com.example.streamsharehost.ui.HostSetupScreen
import com.example.streamsharehost.ui.SharingScreen
import com.example.streamsharehost.ui.SettingsScreen
import com.example.streamsharehost.ui.JoinStreamScreen
import com.example.streamsharehost.ui.PlayerScreen

@Composable
fun MainNavigation() {
  val backStack = rememberNavBackStack(Home)

  NavDisplay(
    backStack = backStack,
    onBack = { backStack.removeLastOrNull() },
    entryProvider =
      entryProvider {
        entry<Home> {
          HomeScreen(
            onNavigateToHostSetup = { backStack.add(HostSetup) },
            onNavigateToJoinStream = { backStack.add(JoinStream) },
            onNavigateToSettings = { backStack.add(Settings) },
            modifier = Modifier.safeDrawingPadding().padding(16.dp)
          )
        }
        entry<HostSetup> {
          HostSetupScreen(
            onNavigateToSharing = { backStack.add(Sharing) },
            onNavigateBack = { backStack.removeLastOrNull() },
            modifier = Modifier.safeDrawingPadding().padding(16.dp)
          )
        }
        entry<Sharing> {
          SharingScreen(
            onNavigateBack = { backStack.removeLastOrNull() },
            modifier = Modifier.safeDrawingPadding().padding(16.dp)
          )
        }
        entry<JoinStream> {
          JoinStreamScreen(
            onNavigateToPlayer = { url, title, subtitle -> backStack.add(Player(url, title, subtitle)) },
            onNavigateBack = { backStack.removeLastOrNull() },
            modifier = Modifier.safeDrawingPadding().padding(16.dp)
          )
        }
        entry<Player> { playerRoute ->
          PlayerScreen(
            streamUrl = playerRoute.streamUrl,
            title = playerRoute.title,
            subtitleUrl = playerRoute.subtitleUrl,
            onNavigateBack = { backStack.removeLastOrNull() }
          )
        }
        entry<Settings> {
          SettingsScreen(
            onNavigateBack = { backStack.removeLastOrNull() },
            modifier = Modifier.safeDrawingPadding().padding(16.dp)
          )
        }
      },
  )
}


