package com.example.streamsharehost

import androidx.activity.compose.BackHandler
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
import com.example.streamsharehost.ui.AboutScreen
import com.example.streamsharehost.ui.JoinStreamScreen

@Composable
fun MainNavigation() {
  val backStack = rememberNavBackStack(Home)

  NavDisplay(
    backStack = backStack,
    onBack = { backStack.removeLastOrNull() },
    entryProvider =
      entryProvider {
        entry<Home> {
          BackHandler(enabled = backStack.size > 1) { backStack.removeLastOrNull() }
          HomeScreen(
            onNavigateToHostSetup = { backStack.add(HostSetup) },
            onNavigateToJoinStream = { backStack.add(JoinStream) },
            onNavigateToAbout = { backStack.add(About) },
            modifier = Modifier.safeDrawingPadding().padding(16.dp)
          )
        }
        entry<HostSetup> {
          BackHandler { backStack.removeLastOrNull() }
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
          BackHandler { backStack.removeLastOrNull() }
          JoinStreamScreen(
            onNavigateBack = { backStack.removeLastOrNull() },
            modifier = Modifier.safeDrawingPadding().padding(16.dp)
          )
        }
        entry<About> {
          BackHandler { backStack.removeLastOrNull() }
          AboutScreen(
            onNavigateBack = { backStack.removeLastOrNull() },
            modifier = Modifier.safeDrawingPadding().padding(16.dp)
          )
        }
      },
  )
}
