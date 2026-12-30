package com.jjtv.admin

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

private val AdminBackground = Color(0xFF071522)
private val AdminPanel = Color(0xFF10283D)
private val AdminPanelAlt = Color(0xFF163650)
private val AdminBlue = Color(0xFF1769AA)
private val AdminGold = Color(0xFFFFC857)
private val AdminText = Color(0xFFF4F7FB)
private val AdminMuted = Color(0xFFA9B8C8)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = AdminGold,
                    secondary = AdminBlue,
                    background = AdminBackground,
                    surface = AdminPanel,
                    onPrimary = AdminBackground,
                    onBackground = AdminText,
                    onSurface = AdminText
                )
            ) {
                JJTVAdminApp()
            }
        }
    }
}

@Composable
private fun JJTVAdminApp() {
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var session by remember { mutableStateOf<AdminSession?>(null) }
    var authError by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var selectedSection by remember { mutableStateOf("Dashboard") }
    val scope = rememberCoroutineScope()

    Surface(modifier = Modifier.fillMaxSize(), color = AdminBackground) {
        val activeSession = session
        if (activeSession != null) {
            AdminDashboard(
                token = activeSession.token,
                role = activeSession.role,
                selectedSection = selectedSection,
                onSelectSection = { selectedSection = it },
                onSignOut = {
                    scope.launch {
                        try { AdminApi.logout(activeSession.token) } catch (_: Exception) { }
                        session = null
                        password = ""
                        authError = null
                    }
                }
            )
        } else {
            AdminLogin(
                email = email,
                onEmailChange = { email = it },
                password = password,
                onPasswordChange = { password = it },
                loading = busy,
                error = authError,
                onLogin = {
                    scope.launch {
                        busy = true
                        authError = null
                        try {
                            session = AdminApi.login(email, password)
                            password = ""
                            selectedSection = "Dashboard"
                        } catch (error: Exception) {
                            authError = error.message ?: "Unable to sign in. Check your connection."
                        } finally {
                            busy = false
                        }
                    }
                }
            )
        }
    }
}

@Composable
private fun AdminLogin(
    email: String,
    onEmailChange: (String) -> Unit,
    password: String,
    onPasswordChange: (String) -> Unit,
    loading: Boolean,
    error: String?,
    onLogin: () -> Unit
) {
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(AdminBackground)
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        val cardWidth = if (maxWidth >= 720.dp) 480.dp else maxWidth
        Column(
            modifier = Modifier
                .width(cardWidth)
                .background(AdminPanel, RoundedCornerShape(28.dp))
                .padding(if (maxWidth >= 720.dp) 36.dp else 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text("JJTV", color = AdminGold, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Text("ADMIN CONTROL", color = AdminText, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold)
            Text(
                "Manage your streaming platform from one secure place.",
                color = AdminMuted,
                fontSize = 14.sp
            )
            Spacer(Modifier.height(4.dp))
            OutlinedTextField(
                value = email,
                onValueChange = onEmailChange,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Administrator email") },
                singleLine = true
            )
            OutlinedTextField(
                value = password,
                onValueChange = onPasswordChange,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Password") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation()
            )
            Button(
                onClick = onLogin,
                enabled = !loading && email.isNotBlank() && password.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(
                    disabledContainerColor = AdminBlue.copy(alpha = 0.45f),
                    disabledContentColor = AdminText.copy(alpha = 0.65f)
                )
            ) {
                Text(if (loading) "SIGNING IN…" else "SECURE SIGN IN")
            }
            Text(
                "Sign in using your administrator account. Credentials are sent only to the JJTV HTTPS API.",
                color = AdminMuted,
                fontSize = 12.sp
            )
            if (error != null) {
                Text(error, color = Color(0xFFFF8A80), fontSize = 12.sp)
            }
        }
    }
}

private val adminSections = listOf(
    "Dashboard", "Channels", "Stream Health", "Categories",
    "EPG & Schedule", "Users", "Subscriptions & Payments", "Parental Controls", "Analytics",
    "Announcements", "Admin Security", "System"
)

@Composable
private fun AdminDashboard(
    token: String,
    role: String,
    selectedSection: String,
    onSelectSection: (String) -> Unit,
    onSignOut: () -> Unit
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val isLargeScreen = maxWidth >= 760.dp
        if (isLargeScreen) {
            Row(Modifier.fillMaxSize()) {
                AdminNavigation(
                    selectedSection = selectedSection,
                    onSelectSection = onSelectSection,
                    modifier = Modifier.width(230.dp).fillMaxSize()
                )
                Column(Modifier.weight(1f).fillMaxSize()) {
                    AdminTopBar(onSignOut)
                    AdminContent(selectedSection, token, role, Modifier.weight(1f))
                }
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                AdminTopBar(onSignOut)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    adminSections.forEach { section ->
                        SectionButton(section, selectedSection == section) {
                            onSelectSection(section)
                        }
                    }
                }
                AdminContent(selectedSection, token, role, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun AdminNavigation(
    selectedSection: String,
    onSelectSection: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier
            .background(AdminPanel)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text("JJTV", color = AdminGold, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
        Text("ADMIN CONTROL", color = AdminMuted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(12.dp))
        adminSections.forEach { section ->
            SectionButton(section, selectedSection == section) {
                onSelectSection(section)
            }
        }
    }
}

@Composable
private fun SectionButton(
    section: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    if (selected) {
        Button(
            onClick = onClick,
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = AdminBlue)
        ) {
            Text(section, color = AdminText)
        }
    } else {
        TextButton(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
            Text(section, color = AdminMuted)
        }
    }
}

@Composable
private fun AdminTopBar(onSignOut: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(AdminPanel)
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column {
            Text("JJTV ADMIN", color = AdminText, fontWeight = FontWeight.Bold)
            Text("Authenticated administration", color = AdminMuted, fontSize = 11.sp)
        }
        TextButton(onClick = onSignOut) {
            Text("Sign out", color = AdminGold)
        }
    }
}

@Composable
private fun AdminContent(section: String, token: String, role: String, modifier: Modifier = Modifier) {
    Column(
        modifier
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(section, color = AdminText, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        if (section == "Channels") {
            ChannelAdminContent(token, role)
        } else if (section == "Subscriptions & Payments") {
            SubscriptionAdminContent(token, role)
        } else if (section == "Dashboard") {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MetricCard("Channels", "—", "Awaiting backend", Modifier.weight(1f))
                MetricCard("Stream health", "—", "Not connected", Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MetricCard("Viewers", "—", "No live analytics", Modifier.weight(1f))
                MetricCard("Alerts", "—", "Monitoring pending", Modifier.weight(1f))
            }
            Text("Administration modules", color = AdminText, fontWeight = FontWeight.Bold)
            adminSections.drop(1).forEach { module ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = AdminPanel),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(module, color = AdminText, fontWeight = FontWeight.Medium)
                        Text("PLANNED", color = AdminGold, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        } else {
            Card(
                colors = CardDefaults.cardColors(containerColor = AdminPanel),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Module foundation ready", color = AdminGold, fontWeight = FontWeight.Bold)
                    Text(
                        "This section is a navigation placeholder. Its live controls will be added only after the secure API and permissions are implemented.",
                        color = AdminMuted,
                        fontSize = 13.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun MetricCard(
    title: String,
    value: String,
    caption: String,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = AdminPanel),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(
            Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(title, color = AdminMuted, fontSize = 11.sp)
            Text(value, color = AdminGold, fontSize = 27.sp, fontWeight = FontWeight.ExtraBold)
            Text(caption, color = AdminMuted, fontSize = 10.sp)
        }
    }
}

@Composable
private fun ChannelAdminContent(token: String, role: String) {
    var channels by remember { mutableStateOf<List<AdminChannel>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var refreshKey by remember { mutableStateOf(0) }
    var name by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("News") }
    var streamUrl by remember { mutableStateOf("") }
    var logoUrl by remember { mutableStateOf("") }
    var editingChannel by remember { mutableStateOf<AdminChannel?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(token, refreshKey) {
        loading = true
        try { channels = AdminApi.channels(token); message = null }
        catch (error: Exception) { message = error.message ?: "Unable to load channels" }
        finally { loading = false }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Live catalogue", color = AdminGold, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        Text("New channels are saved inactive. Only an authorized administrator can activate them.", color = AdminMuted, fontSize = 12.sp)
        Card(colors = CardDefaults.cardColors(containerColor = AdminPanel), shape = RoundedCornerShape(16.dp)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(if (editingChannel == null) "Add channel" else "Edit channel", color = AdminText, fontWeight = FontWeight.Bold)
                OutlinedTextField(value = name, onValueChange = { name = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Channel name") }, singleLine = true)
                OutlinedTextField(value = category, onValueChange = { category = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Category") }, singleLine = true)
                OutlinedTextField(value = streamUrl, onValueChange = { streamUrl = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Authorized stream URL") }, singleLine = true)
                OutlinedTextField(value = logoUrl, onValueChange = { logoUrl = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Logo URL (optional)") }, singleLine = true)
                Button(onClick = {
                    scope.launch {
                        saving = true
                        try {
                            val selected = editingChannel
                            if (selected == null) {
                                AdminApi.createChannel(token, name, category, streamUrl, logoUrl.ifBlank { null })
                                message = "Channel added as inactive. Verify it before activation."
                            } else {
                                AdminApi.updateChannel(token, selected.id, name, category, streamUrl, logoUrl.ifBlank { null }, selected.language, selected.country)
                                message = "Channel details updated."
                                editingChannel = null
                            }
                            name = ""; streamUrl = ""; logoUrl = ""
                            refreshKey++
                        } catch (error: Exception) { message = error.message ?: "Could not add channel" }
                        finally { saving = false }
                    }
                }, enabled = !saving && name.isNotBlank() && category.isNotBlank() && streamUrl.startsWith("https://")) {
                    Text(if (saving) "Saving…" else if (editingChannel == null) "Add inactive channel" else "Save channel")
                }
                if (editingChannel != null) {
                    TextButton(onClick = { editingChannel = null; name = ""; category = "News"; streamUrl = ""; logoUrl = "" }) {
                        Text("Cancel edit", color = AdminMuted)
                    }
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            Text("Channels (" + channels.size + ")", color = AdminText, fontWeight = FontWeight.Bold)
            TextButton(onClick = { refreshKey++ }, enabled = !loading) { Text("Refresh", color = AdminGold) }
        }
        if (loading) Text("Loading catalogue…", color = AdminMuted)
        if (message != null) Text(message!!, color = AdminGold, fontSize = 12.sp)
        channels.forEachIndexed { index, channel ->
            Card(colors = CardDefaults.cardColors(containerColor = AdminPanel), shape = RoundedCornerShape(14.dp)) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.weight(1f)) {
                            Text(channel.name, color = AdminText, fontWeight = FontWeight.Bold)
                            Text(channel.category, color = AdminMuted, fontSize = 11.sp)
                        }
                        Text(if (channel.isActive) "ACTIVE" else "INACTIVE", color = if (channel.isActive) Color(0xFF8FE3B0) else AdminGold, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }
                    Text(channel.streamUrl, color = AdminMuted, fontSize = 10.sp, maxLines = 1)
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (role in listOf("owner", "admin", "editor")) {
                            TextButton(onClick = {
                                editingChannel = channel
                                name = channel.name; category = channel.category
                                streamUrl = channel.streamUrl; logoUrl = channel.logoUrl.orEmpty()
                            }) { Text("Edit", color = AdminGold) }
                        }
                        if (role == "owner" || role == "admin") {
                            TextButton(onClick = {
                                scope.launch {
                                    try { AdminApi.deleteChannel(token, channel.id); message = "Channel removed from the active catalogue."; refreshKey++ }
                                    catch (error: Exception) { message = error.message ?: "Channel removal failed" }
                                }
                            }) { Text("Remove", color = AdminGold) }
                            TextButton(onClick = {
                                if (index > 0) scope.launch {
                                    val ordered = channels.toMutableList()
                                    val moved = ordered.removeAt(index); ordered.add(index - 1, moved)
                                    try { AdminApi.reorderChannels(token, ordered.map { it.id }); message = "Channel order saved."; refreshKey++ }
                                    catch (error: Exception) { message = error.message ?: "Could not reorder channels" }
                                }
                            }, enabled = index > 0) { Text("↑", color = AdminGold) }
                            TextButton(onClick = {
                                if (index < channels.lastIndex) scope.launch {
                                    val ordered = channels.toMutableList()
                                    val moved = ordered.removeAt(index); ordered.add(index + 1, moved)
                                    try { AdminApi.reorderChannels(token, ordered.map { it.id }); message = "Channel order saved."; refreshKey++ }
                                    catch (error: Exception) { message = error.message ?: "Could not reorder channels" }
                                }
                            }, enabled = index < channels.lastIndex) { Text("↓", color = AdminGold) }
                            TextButton(onClick = {
                                scope.launch {
                                    try {
                                        AdminApi.setActive(token, channel.id, !channel.isActive)
                                        message = if (channel.isActive) "Channel deactivated." else "Channel activated."
                                        refreshKey++
                                    } catch (error: Exception) { message = error.message ?: "Activation update failed" }
                                }
                            }) { Text(if (channel.isActive) "Deactivate" else "Activate", color = AdminGold) }
                        }
                    }
                }
            }
        }
    }
}


@Composable
private fun SubscriptionAdminContent(token: String, role: String) {
    val currencies = listOf("UGX", "KES", "TZS", "USD", "EUR")
    var currency by remember { mutableStateOf("TZS") }
    var plans by remember { mutableStateOf<List<SubscriptionPlan>>(emptyList()) }
    var subscribers by remember { mutableStateOf<List<AdminSubscription>>(emptyList()) }
    var code by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var amount by remember { mutableStateOf("") }
    var interval by remember { mutableStateOf("month") }
    var intervalCount by remember { mutableStateOf("1") }
    var channelIds by remember { mutableStateOf("") }
    var providerPlanId by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var refresh by remember { mutableStateOf(0) }
    val canManage = role == "owner" || role == "admin"
    val scope = rememberCoroutineScope()
    LaunchedEffect(token, refresh) {
        busy = true
        try {
            plans = AdminApi.subscriptionPlans(token)
            subscribers = AdminApi.subscriptions(token)
            message = null
        } catch (e: Exception) { message = e.message ?: "Unable to load subscriptions" }
        finally { busy = false }
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Flutterwave • Visa & Mastercard", color = AdminGold, fontWeight = FontWeight.Bold)
        Text("Each plan can use its own currency.", color = AdminMuted, fontSize = 12.sp)
        if (canManage) {
            Card(colors = CardDefaults.cardColors(containerColor = AdminPanel), shape = RoundedCornerShape(16.dp)) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Text("Create subscription plan", color = AdminGold, fontWeight = FontWeight.Bold)
                    OutlinedTextField(value=code,onValueChange={code=it},modifier=Modifier.fillMaxWidth(),label={Text("Plan code")},singleLine=true)
                    OutlinedTextField(value=name,onValueChange={name=it},modifier=Modifier.fillMaxWidth(),label={Text("Plan name")},singleLine=true)
                    Text("Currency: $currency", color=AdminText, fontWeight=FontWeight.Bold)
                    Row(horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                        currencies.forEach { c ->
                            TextButton(onClick={currency=c}) { Text(c,color=if(currency==c) AdminGold else AdminMuted) }
                        }
                    }
                    OutlinedTextField(value=amount,onValueChange={amount=it.filter { ch -> ch.isDigit() || ch == 46.toChar() }},modifier=Modifier.fillMaxWidth(),label={Text("Price in $currency")},singleLine=true)
                    OutlinedTextField(value=interval,onValueChange={interval=it.lowercase()},modifier=Modifier.fillMaxWidth(),label={Text("Interval: day, week, month, year")},singleLine=true)
                    OutlinedTextField(value=intervalCount,onValueChange={intervalCount=it.filter(Char::isDigit)},modifier=Modifier.fillMaxWidth(),label={Text("Interval count")},singleLine=true)
                    OutlinedTextField(value=channelIds,onValueChange={channelIds=it},modifier=Modifier.fillMaxWidth(),label={Text("Channel IDs (comma-separated)")},singleLine=true)
                    OutlinedTextField(value=providerPlanId,onValueChange={providerPlanId=it},modifier=Modifier.fillMaxWidth(),label={Text("Flutterwave recurring plan ID (optional)")},singleLine=true)
                    Button(
                        enabled=!busy && code.matches(Regex("[a-zA-Z0-9-]{2,40}")) && name.isNotBlank() &&
                            (amount.toBigDecimalOrNull() ?: java.math.BigDecimal.ZERO) > java.math.BigDecimal.ZERO &&
                            interval in listOf("day","week","month","year") && (intervalCount.toIntOrNull() ?: 0) in 1..365,
                        onClick={
                            scope.launch {
                                busy=true
                                try {
                                    val scale=if(currency=="USD" || currency=="EUR") 2 else 0
                                    val amountMinor=amount.toBigDecimal().movePointRight(scale).setScale(0,java.math.RoundingMode.UNNECESSARY).longValueExact()
                                    val ids=channelIds.split(",").mapNotNull { it.trim().toLongOrNull() }
                                    AdminApi.createSubscriptionPlan(token,code,name,amountMinor,interval,intervalCount.toInt(),providerPlanId.ifBlank{null},ids,currency)
                                    code="";name="";amount="";channelIds="";providerPlanId=""
                                    message="Plan saved in $currency."
                                    refresh++
                                } catch(e:Exception) { message=e.message ?: "Unable to save plan" }
                                finally { busy=false }
                            }
                        }
                    ) { Text("Create plan") }
                }
            }
        }
        Text("Plans (${plans.size})",color=AdminText,fontWeight=FontWeight.Bold)
        plans.forEachIndexed { index, plan ->
            Card(colors=CardDefaults.cardColors(containerColor=AdminPanel),shape=RoundedCornerShape(14.dp)) {
                Column(Modifier.fillMaxWidth().padding(12.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                    Text(plan.name,color=AdminText,fontWeight=FontWeight.Bold)
                    Text("${plan.amount} ${plan.currency} • every ${plan.intervalCount} ${plan.intervalUnit}",color=AdminMuted,fontSize=12.sp)
                    if (canManage) {
                        Row(horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                            TextButton(onClick={
                                if(index>0) scope.launch {
                                    val ordered=plans.toMutableList()
                                    val moved=ordered.removeAt(index);ordered.add(index-1,moved)
                                    try { AdminApi.reorderSubscriptionPlans(token,ordered.map{it.id});message="Subscription plan order saved.";refresh++ }
                                    catch(e:Exception){message=e.message ?: "Could not reorder plans"}
                                }
                            },enabled=index>0){Text("Move up",color=AdminGold)}
                            TextButton(onClick={
                                if(index<plans.lastIndex) scope.launch {
                                    val ordered=plans.toMutableList()
                                    val moved=ordered.removeAt(index);ordered.add(index+1,moved)
                                    try { AdminApi.reorderSubscriptionPlans(token,ordered.map{it.id});message="Subscription plan order saved.";refresh++ }
                                    catch(e:Exception){message=e.message ?: "Could not reorder plans"}
                                }
                            },enabled=index<plans.lastIndex){Text("Move down",color=AdminGold)}
                        }
                    }
                }
            }
        }
        Text("Subscribers (${subscribers.size})",color=AdminText,fontWeight=FontWeight.Bold)
        subscribers.forEach { sub ->
            Card(colors=CardDefaults.cardColors(containerColor=AdminPanel),shape=RoundedCornerShape(14.dp)) {
                Column(Modifier.fillMaxWidth().padding(12.dp)) {
                    Text(sub.customerEmail,color=AdminText,fontWeight=FontWeight.Bold)
                    Text("${sub.planName} • ${sub.amount} ${sub.currency}",color=AdminMuted,fontSize=12.sp)
                    Text("Status: ${sub.status}",color=AdminGold,fontSize=11.sp)
                }
            }
        }
        if(message!=null) Text(message!!,color=AdminGold,fontSize=12.sp)
    }
}
