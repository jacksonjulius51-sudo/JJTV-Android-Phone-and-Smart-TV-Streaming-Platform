package com.jjtv.admin

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

private val ManageGold = Color(0xFFFFC857)
private val ManageMuted = Color(0xFF9AA9BC)
private val ManageSurface = Color(0xFF111B2A)

@Composable
fun ChannelManagementScreen(session: AdminLoginResult) {
    val scope = rememberCoroutineScope()
    var channels by remember { mutableStateOf<List<AdminChannel>>(emptyList()) }
    var name by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("Entertainment") }
    var stream by remember { mutableStateOf("") }
    var logo by remember { mutableStateOf("") }
    var language by remember { mutableStateOf("English") }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("Loading channels…") }

    fun refresh() {
        scope.launch {
            busy = true
            try {
                channels = withContext(Dispatchers.IO) { AdminManagementApi.listChannels(session.apiBaseUrl, session.accessToken) }
                message = "${channels.size} channels loaded."
            } catch (e: Exception) { message = e.message ?: "Could not load channels." }
            finally { busy = false }
        }
    }
    LaunchedEffect(session.accessToken) { refresh() }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Text("CHANNEL CATALOGUE", color = ManageGold, fontSize = 12.sp)
        Text("Add, remove and arrange channels", color = Color.White, fontSize = 20.sp)
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(name,{name=it},Modifier.fillMaxWidth(),label={Text("Channel name")},singleLine=true)
        OutlinedTextField(category,{category=it},Modifier.fillMaxWidth(),label={Text("Category")},singleLine=true)
        OutlinedTextField(stream,{stream=it},Modifier.fillMaxWidth(),label={Text("HTTPS stream URL")},singleLine=true)
        OutlinedTextField(logo,{logo=it},Modifier.fillMaxWidth(),label={Text("Logo URL (optional)")},singleLine=true)
        OutlinedTextField(language,{language=it},Modifier.fillMaxWidth(),label={Text("Language")},singleLine=true)
        Button(onClick={
            scope.launch {
                busy=true
                try {
                    withContext(Dispatchers.IO) { AdminManagementApi.createChannel(session.apiBaseUrl,session.accessToken,name.trim(),category.trim(),stream.trim(),logo.trim().ifBlank{null},language.trim().ifBlank{null}) }
                    name=""; stream=""; logo=""
                    message="Channel added."; refresh()
                } catch(e:Exception) { message=e.message ?: "Could not add channel." }
                finally { busy=false }
            }
        },enabled=!busy && name.isNotBlank() && category.isNotBlank() && stream.startsWith("https://",true),modifier=Modifier.fillMaxWidth()) { Text("Add channel") }
        Text(message,color=ManageMuted,fontSize=12.sp)
        Spacer(Modifier.height(12.dp))
        channels.forEachIndexed { index, channel ->
            Card(colors=CardDefaults.cardColors(containerColor=ManageSurface),modifier=Modifier.fillMaxWidth().padding(bottom=8.dp)) {
                Column(Modifier.padding(12.dp)) {
                    Text(channel.name,color=Color.White)
                    Text("${channel.category} · ${if(channel.isActive) "Active" else "Inactive"} · Order ${channel.sortOrder}",color=ManageMuted,fontSize=11.sp)
                    Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(onClick={
                            val ids=channels.map{it.id}.toMutableList()
                            if(index>0) { val x=ids[index-1]; ids[index-1]=ids[index]; ids[index]=x
                                scope.launch { try { withContext(Dispatchers.IO){AdminManagementApi.reorderChannels(session.apiBaseUrl,session.accessToken,ids)}; refresh() } catch(e:Exception){message=e.message ?: "Reorder failed"} }
                            }
                        },enabled=index>0 && !busy) { Text("Move up") }
                        OutlinedButton(onClick={
                            val ids=channels.map{it.id}.toMutableList()
                            if(index<ids.lastIndex) { val x=ids[index+1]; ids[index+1]=ids[index]; ids[index]=x
                                scope.launch { try { withContext(Dispatchers.IO){AdminManagementApi.reorderChannels(session.apiBaseUrl,session.accessToken,ids)}; refresh() } catch(e:Exception){message=e.message ?: "Reorder failed"} }
                            }
                        },enabled=index<channels.lastIndex && !busy) { Text("Move down") }
                        TextButton(onClick={
                            scope.launch { try { withContext(Dispatchers.IO){AdminManagementApi.removeChannel(session.apiBaseUrl,session.accessToken,channel.id)}; message="Channel deactivated."; refresh() } catch(e:Exception){message=e.message ?: "Remove failed"} }
                        },enabled=!busy) { Text("Remove",color=Color(0xFFFF8A80)) }
                    }
                }
            }
        }
        OutlinedButton(onClick={refresh()},enabled=!busy,modifier=Modifier.fillMaxWidth()){Text("Refresh catalogue")}
    }
}

@Composable
fun SubscriptionManagementScreen(session: AdminLoginResult) {
    val scope= rememberCoroutineScope()
    var plans by remember { mutableStateOf<List<AdminSubscriptionPlan>>(emptyList()) }
    var name by remember { mutableStateOf("") }
    var price by remember { mutableStateOf("0") }
    var currency by remember { mutableStateOf("TZS") }
    var days by remember { mutableStateOf("30") }
    var description by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("Loading plans…") }
    var busy by remember { mutableStateOf(false) }

    fun refresh() {
        scope.launch {
            busy=true
            try { plans=withContext(Dispatchers.IO){AdminManagementApi.listPlans(session.apiBaseUrl,session.accessToken)}; message="${plans.size} plans loaded." }
            catch(e:Exception){message=e.message ?: "Could not load plans."}
            finally{busy=false}
        }
    }
    LaunchedEffect(session.accessToken){refresh()}

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Text("SUBSCRIPTION PLANS",color=ManageGold,fontSize=12.sp)
        Text("Create, assign and arrange packages",color=Color.White,fontSize=20.sp)
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(name,{name=it},Modifier.fillMaxWidth(),label={Text("Plan name")},singleLine=true)
        OutlinedTextField(description,{description=it},Modifier.fillMaxWidth(),label={Text("Description")},singleLine=true)
        OutlinedTextField(price,{price=it},Modifier.fillMaxWidth(),label={Text("Price (minor currency units)")},singleLine=true)
        OutlinedTextField(currency,{currency=it.uppercase()},Modifier.fillMaxWidth(),label={Text("Currency code")},singleLine=true)
        OutlinedTextField(days,{days=it},Modifier.fillMaxWidth(),label={Text("Duration in days")},singleLine=true)
        Button(onClick={
            scope.launch {
                busy=true
                try {
                    withContext(Dispatchers.IO){AdminManagementApi.createPlan(session.apiBaseUrl,session.accessToken,name.trim(),description.trim().ifBlank{null},price.toLong(),currency.trim().uppercase(),days.toInt())}
                    name="";description="";message="Plan created.";refresh()
                } catch(e:Exception){message=e.message ?: "Could not create plan."}
                finally{busy=false}
            }
        },enabled=!busy && name.isNotBlank() && (price.toLongOrNull() ?: -1)>=0 && (days.toIntOrNull() ?: 0)>0 && currency.length==3,modifier=Modifier.fillMaxWidth()){Text("Create subscription plan")}
        Text(message,color=ManageMuted,fontSize=12.sp)
        Spacer(Modifier.height(12.dp))
        plans.forEachIndexed { index, plan ->
            var assignedIds by remember(plan.id,plan.channelIds){mutableStateOf(plan.channelIds.joinToString(","))}
            Card(colors=CardDefaults.cardColors(containerColor=ManageSurface),modifier=Modifier.fillMaxWidth().padding(bottom=8.dp)) {
                Column(Modifier.padding(12.dp)) {
                    Text(plan.name,color=Color.White)
                    Text("${plan.currency} ${plan.priceMinor} · ${plan.durationDays} days · ${if(plan.isActive) "Active" else "Inactive"}",color=ManageMuted,fontSize=11.sp)
                    OutlinedTextField(assignedIds,{assignedIds=it},Modifier.fillMaxWidth(),label={Text("Channel IDs included (comma separated)")},singleLine=true)
                    Button(onClick={
                        scope.launch {
                            try {
                                val ids=assignedIds.split(",").mapNotNull{it.trim().toIntOrNull()}
                                withContext(Dispatchers.IO){AdminManagementApi.updatePlan(session.apiBaseUrl,session.accessToken,plan.id,JSONObject().put("channelIds",JSONArray(ids)))}
                                message="Channel assignment saved.";refresh()
                            }catch(e:Exception){message=e.message ?: "Assignment failed"}
                        }
                    },modifier=Modifier.fillMaxWidth()){Text("Save channel assignment")}
                    Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(onClick={
                            val ids=plans.map{it.id}.toMutableList()
                            if(index>0){val x=ids[index-1];ids[index-1]=ids[index];ids[index]=x
                                scope.launch{try{withContext(Dispatchers.IO){AdminManagementApi.reorderPlans(session.apiBaseUrl,session.accessToken,ids)};refresh()}catch(e:Exception){message=e.message ?: "Reorder failed"}}
                            }
                        },enabled=index>0){Text("Move up")}
                        OutlinedButton(onClick={
                            val ids=plans.map{it.id}.toMutableList()
                            if(index<ids.lastIndex){val x=ids[index+1];ids[index+1]=ids[index];ids[index]=x
                                scope.launch{try{withContext(Dispatchers.IO){AdminManagementApi.reorderPlans(session.apiBaseUrl,session.accessToken,ids)};refresh()}catch(e:Exception){message=e.message ?: "Reorder failed"}}
                            }
                        },enabled=index<plans.lastIndex){Text("Move down")}
                        TextButton(onClick={
                            scope.launch{try{withContext(Dispatchers.IO){AdminManagementApi.deactivatePlan(session.apiBaseUrl,session.accessToken,plan.id)};message="Plan deactivated.";refresh()}catch(e:Exception){message=e.message ?: "Deactivate failed"}}
                        }){Text("Deactivate",color=Color(0xFFFF8A80))}
                    }
                }
            }
        }
        OutlinedButton(onClick={refresh()},enabled=!busy,modifier=Modifier.fillMaxWidth()){Text("Refresh plans")}
    }
}
