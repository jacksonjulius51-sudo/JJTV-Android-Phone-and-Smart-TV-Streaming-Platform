package com.jjtv.admin

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val Ink = Color(0xFF080D16)
private val SurfaceDark = Color(0xFF111B2A)
private val Blue = Color(0xFF1769AA)
private val Gold = Color(0xFFFFC857)
private val Muted = Color(0xFF9AA9BC)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { JJTVAdminApp() }
    }
}

private data class AdminSection(val title: String, val subtitle: String, val icon: ImageVector)

@Composable
private fun JJTVAdminApp() {
    var session by remember { mutableStateOf<AdminLoginResult?>(null) }
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Gold,
            secondary = Blue,
            background = Ink,
            surface = SurfaceDark,
            onBackground = Color.White,
            onSurface = Color.White
        )
    ) {
        val activeSession = session
        if (activeSession == null) {
            AdminLoginScreen(onSuccess = { session = it })
        } else {
            Column(Modifier.fillMaxSize().background(Ink)) {
                Row(
                    Modifier.fillMaxWidth().background(SurfaceDark).padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("SIGNED IN", color = Gold, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        Text(activeSession.displayName + " · " + activeSession.role, color = Color.White, fontSize = 12.sp)
                    }
                    TextButton(onClick = { session = null }) {
                        Text("Sign out", color = Gold)
                    }
                }
                Box(Modifier.weight(1f)) { AdminDashboard(activeSession) }
            }
        }
    }
}

@Composable
private fun AdminLoginScreen(onSuccess: (AdminLoginResult) -> Unit) {
    var apiUrl by remember { mutableStateOf(BuildConfig.JJTV_ADMIN_API_BASE_URL) }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    Column(
        Modifier.fillMaxSize().background(Ink).verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Text("JJTV ADMIN", color = Gold, fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
        Spacer(Modifier.height(8.dp))
        Text("Secure sign in", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        Text("Use your individual administrator account. Viewer credentials are not accepted here.", color = Muted, fontSize = 13.sp)
        Spacer(Modifier.height(24.dp))
        OutlinedTextField(
            value = apiUrl,
            onValueChange = { apiUrl = it; error = null },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text("JJTV API HTTPS URL") },
            placeholder = { Text("https://your-jjtv-api.workers.dev") }
        )
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = email,
            onValueChange = { email = it; error = null },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
            label = { Text("Administrator email") }
        )
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = password,
            onValueChange = { password = it; error = null },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            label = { Text("Password") }
        )
        if (error != null) {
            Spacer(Modifier.height(10.dp))
            Text(error.orEmpty(), color = Color(0xFFFF8A80), fontSize = 12.sp)
        }
        Spacer(Modifier.height(18.dp))
        Button(
            onClick = {
                error = null
                busy = true
                scope.launch {
                    try {
                        val result = withContext(Dispatchers.IO) {
                            AdminApi.login(apiUrl, email, password)
                        }
                        password = ""
                        onSuccess(result)
                    } catch (failure: Exception) {
                        error = failure.message ?: "Unable to sign in. Check the API URL and connection."
                    } finally {
                        busy = false
                    }
                }
            },
            enabled = !busy && apiUrl.isNotBlank() && email.isNotBlank() && password.isNotBlank(),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(if (busy) "Signing in…" else "Sign in securely")
        }
        Spacer(Modifier.height(12.dp))
        Text("Passwords and access tokens are not written to source code. The current session stays in memory and expires server-side after 30 minutes.", color = Muted, fontSize = 11.sp)
    }
}

@Composable
private fun AdminDashboard(session: AdminLoginResult) {
    val sections = listOf(
        AdminSection("Channels", "Catalogue, categories and stream checks", Icons.Default.Tv),
        AdminSection("Subscriptions", "Plans, trials and renewals", Icons.Default.CardMembership),
        AdminSection("Payments", "Transactions, refunds and providers", Icons.Default.Payments),
        AdminSection("Currencies", "Currency list, rates and regional prices", Icons.Default.CurrencyExchange),
        AdminSection("Users & devices", "Accounts, sessions and access", Icons.Default.People),
        AdminSection("Notifications", "Viewer announcements and reminders", Icons.Default.Notifications),
        AdminSection("Reports", "Revenue, growth and engagement", Icons.Default.BarChart),
        AdminSection("Security", "Staff roles, sign-ins and audit history", Icons.Default.Security),
        AdminSection("System settings", "Maintenance, backups and service status", Icons.Default.Settings)
    )
    var selected by remember { mutableStateOf("Overview") }

    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Gold,
            secondary = Blue,
            background = Ink,
            surface = SurfaceDark,
            onBackground = Color.White,
            onSurface = Color.White
        )
    ) {
        Row(Modifier.fillMaxSize().background(Ink)) {
            Column(
                Modifier.width(76.dp).fillMaxHeight().background(SurfaceDark).padding(vertical = 18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                Text("JJ", color = Gold, fontWeight = FontWeight.Black, fontSize = 23.sp)
                listOf(Icons.Default.Dashboard, Icons.Default.Tv, Icons.Default.People, Icons.Default.Settings).forEachIndexed { i, icon ->
                    Icon(icon, contentDescription = null, tint = if ((i == 0 && selected == "Overview") || (i == 1 && selected == "Channels") || (i == 2 && selected == "Users & devices") || (i == 3 && selected == "System settings")) Gold else Muted, modifier = Modifier.size(23.dp).clickable { selected = listOf("Overview", "Channels", "Users & devices", "System settings")[i] })
                }
            }
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("JJTV ADMIN", color = Gold, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                        Text(selected, color = Color.White, fontSize = 27.sp, fontWeight = FontWeight.Bold)
                    }
                    Surface(color = Blue.copy(alpha = .25f), shape = RoundedCornerShape(50)) {
                        Row(Modifier.padding(horizontal = 11.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.AdminPanelSettings, null, tint = Gold, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("ADMIN", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                Spacer(Modifier.height(20.dp))
                if (selected == "Channels") { ChannelManagementScreen(session) }\n                else if (selected == "Subscriptions") { SubscriptionManagementScreen(session) }\n                else {\n                Text("Platform overview", color = Muted, fontSize = 13.sp)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    MetricCard("Viewers", "—", "Live count", Modifier.weight(1f))
                    MetricCard("Subscribers", "—", "Active plans", Modifier.weight(1f))
                }
                Spacer(Modifier.height(9.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    MetricCard("Revenue", "—", "Selected period", Modifier.weight(1f))
                    MetricCard("Payments", "—", "Needs review", Modifier.weight(1f))
                }
                Spacer(Modifier.height(22.dp))
                Text("CONTROL CENTRE", color = Gold, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.8.sp)
                Spacer(Modifier.height(10.dp))
                sections.forEach { section ->
                    SectionCard(section, selected == section.title) { selected = section.title }
                    Spacer(Modifier.height(9.dp))
                }
                Spacer(Modifier.height(14.dp))
                Text("Secure Admin session active · Management changes are sent to the authenticated API.", color = Muted, fontSize = 11.sp)\n                }
            }
        }
    }
}

@Composable
private fun MetricCard(label: String, value: String, hint: String, modifier: Modifier = Modifier) {
    Card(modifier, colors = CardDefaults.cardColors(containerColor = SurfaceDark), shape = RoundedCornerShape(15.dp)) {
        Column(Modifier.padding(13.dp)) {
            Text(label, color = Muted, fontSize = 11.sp)
            Spacer(Modifier.height(6.dp))
            Text(value, color = Gold, fontSize = 23.sp, fontWeight = FontWeight.Bold)
            Text(hint, color = Muted, fontSize = 10.sp)
        }
    }
}

@Composable
private fun SectionCard(section: AdminSection, active: Boolean, onClick: () -> Unit) {
    Card(
        Modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = if (active) Blue.copy(alpha = .38f) else SurfaceDark),
        shape = RoundedCornerShape(14.dp)
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(section.icon, null, tint = Gold, modifier = Modifier.size(24.dp))
            Spacer(Modifier.width(13.dp))
            Column(Modifier.weight(1f)) {
                Text(section.title, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Text(section.subtitle, color = Muted, fontSize = 11.sp)
            }
            Icon(Icons.Default.ChevronRight, null, tint = Muted)
        }
    }
}
