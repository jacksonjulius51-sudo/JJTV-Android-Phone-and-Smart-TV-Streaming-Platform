import { authenticateAdmin } from "./admin-auth";

interface AdminEnv { DB: D1Database; ADMIN_JWT_SECRET?: string; }
const reply = (body: unknown, status = 200) => Response.json(body, { status, headers: { "cache-control": "no-store" } });
const canManage = (role: string) => ["super_admin", "admin", "catalogue_manager"].includes(role);
const validUrl = (value: unknown): value is string => {
  if (typeof value !== "string") return false;
  try { const u = new URL(value); return u.protocol === "https:" || u.protocol === "http:"; } catch { return false; }
};
const cleanText = (v: unknown, max = 160) => typeof v === "string" ? v.trim().slice(0, max) : "";

export async function handleAdminManagement(request: Request, env: AdminEnv): Promise<Response | null> {
  const url = new URL(request.url);
  const path = url.pathname;
  if (!path.startsWith("/api/admin/channels") && !path.startsWith("/api/admin/subscription-plans")) return null;
  const admin = await authenticateAdmin(request, env);
  if (!admin) return reply({ error: "Unauthorized" }, 401);
  if (!canManage(admin.role)) return reply({ error: "Forbidden" }, 403);
  const db = env.DB;

  if (path === "/api/admin/channels" && request.method === "GET") {
    const rows = await db.prepare("SELECT id,name,category,stream_url AS streamUrl,logo_url AS logoUrl,language,is_active AS isActive,sort_order AS sortOrder FROM channels ORDER BY sort_order,name").all();
    return reply({ channels: rows.results || [] });
  }
  if (path === "/api/admin/channels" && request.method === "POST") {
    const b = await request.json() as Record<string, unknown>;
    const name = cleanText(b.name), category = cleanText(b.category), streamUrl = b.streamUrl;
    if (!name || !category || !validUrl(streamUrl)) return reply({ error: "name, category and a valid HTTP(S) streamUrl are required" }, 400);
    const result = await db.prepare("INSERT INTO channels(name,category,stream_url,logo_url,language,is_active,sort_order) VALUES(?,?,?,?,?,?,?) RETURNING id")
      .bind(name,category,streamUrl,cleanText(b.logoUrl,1000)||null,cleanText(b.language,40)||null,b.isActive===false?0:1,Number.isInteger(b.sortOrder)?Number(b.sortOrder):1000).first<{id:number}>();
    return reply({ created: true, id: result?.id }, 201);
  }
  const channelMatch = path.match(/^\/api\/admin\/channels\/(\d+)$/);
  if (channelMatch && request.method === "PATCH") {
    const id = Number(channelMatch[1]), b = await request.json() as Record<string, unknown>;
    if (b.streamUrl !== undefined && !validUrl(b.streamUrl)) return reply({error:"streamUrl must be a valid HTTP(S) URL"},400);
    const current = await db.prepare("SELECT id FROM channels WHERE id=?").bind(id).first();
    if (!current) return reply({error:"Channel not found"},404);
    const result = await db.prepare("UPDATE channels SET name=COALESCE(?,name),category=COALESCE(?,category),stream_url=COALESCE(?,stream_url),logo_url=CASE WHEN ?=1 THEN ? ELSE logo_url END,language=CASE WHEN ?=1 THEN ? ELSE language END,is_active=COALESCE(?,is_active),sort_order=COALESCE(?,sort_order),updated_at=CURRENT_TIMESTAMP WHERE id=?")
      .bind(b.name===undefined?null:cleanText(b.name),b.category===undefined?null:cleanText(b.category),b.streamUrl??null,b.logoUrl===null||b.logoUrl!==undefined?1:0,b.logoUrl===null?null:cleanText(b.logoUrl,1000),b.language===null||b.language!==undefined?1:0,b.language===null?null:cleanText(b.language,40),typeof b.isActive==="boolean"?(b.isActive?1:0):null,Number.isInteger(b.sortOrder)?Number(b.sortOrder):null,id).run();
    return reply({updated:result.meta.changes>0});
  }
  if (channelMatch && request.method === "DELETE") {
    const result = await db.prepare("UPDATE channels SET is_active=0,updated_at=CURRENT_TIMESTAMP WHERE id=?").bind(Number(channelMatch[1])).run();
    return reply({removed:result.meta.changes>0,softDeleted:true});
  }
  if (path === "/api/admin/channels/reorder" && request.method === "POST") {
    const b = await request.json() as {ids?:unknown};
    if (!Array.isArray(b.ids) || b.ids.length>5000 || !b.ids.every(Number.isInteger)) return reply({error:"ids must be an array of channel IDs"},400);
    const statements = b.ids.map((id,index)=>db.prepare("UPDATE channels SET sort_order=?,updated_at=CURRENT_TIMESTAMP WHERE id=?").bind(index,id));
    if (statements.length) await db.batch(statements);
    return reply({reordered:statements.length});
  }

  if (path === "/api/admin/subscription-plans" && request.method === "GET") {
    const rows = await db.prepare("SELECT p.id,p.name,p.description,p.price_minor AS priceMinor,p.currency,p.duration_days AS durationDays,p.is_active AS isActive,p.sort_order AS sortOrder,COALESCE(json_group_array(pc.channel_id) FILTER (WHERE pc.channel_id IS NOT NULL),'[]') AS channelIds FROM subscription_plans p LEFT JOIN plan_channels pc ON pc.plan_id=p.id GROUP BY p.id ORDER BY p.sort_order,p.id").all();
    return reply({plans:(rows.results||[]).map((row:any)=>({...row,channelIds:typeof row.channelIds==="string"?JSON.parse(row.channelIds):row.channelIds}))});
  }
  if (path === "/api/admin/subscription-plans" && request.method === "POST") {
    const b=await request.json() as Record<string,unknown>, name=cleanText(b.name), currency=cleanText(b.currency,3).toUpperCase();
    if(!name||! /^[A-Z]{3}$/.test(currency)||!Number.isSafeInteger(b.priceMinor)||Number(b.priceMinor)<0||!Number.isInteger(b.durationDays)||Number(b.durationDays)<1||Number(b.durationDays)>3660) return reply({error:"Provide name, ISO currency, non-negative priceMinor and durationDays (1–3660)"},400);
    const row=await db.prepare("INSERT INTO subscription_plans(name,description,price_minor,currency,duration_days,is_active,sort_order) VALUES(?,?,?,?,?,?,?) RETURNING id").bind(name,cleanText(b.description,1000)||null,Number(b.priceMinor),currency,Number(b.durationDays),b.isActive===false?0:1,Number.isInteger(b.sortOrder)?Number(b.sortOrder):1000).first<{id:number}>();
    return reply({created:true,id:row?.id},201);
  }
  const planMatch=path.match(/^\/api\/admin\/subscription-plans\/(\d+)$/);
  if(planMatch&&request.method==="PATCH"){
    const id=Number(planMatch[1]),b=await request.json() as Record<string,unknown>;
    const exists=await db.prepare("SELECT id FROM subscription_plans WHERE id=?").bind(id).first(); if(!exists)return reply({error:"Plan not found"},404);
    if(b.currency!==undefined&&!/^[A-Za-z]{3}$/.test(String(b.currency)))return reply({error:"currency must be a three-letter ISO code"},400);
    if(b.priceMinor!==undefined&&(!Number.isSafeInteger(b.priceMinor)||Number(b.priceMinor)<0))return reply({error:"priceMinor must be a non-negative integer"},400);
    if(b.durationDays!==undefined&&(!Number.isInteger(b.durationDays)||Number(b.durationDays)<1||Number(b.durationDays)>3660))return reply({error:"durationDays must be between 1 and 3660"},400);
    await db.prepare("UPDATE subscription_plans SET name=COALESCE(?,name),description=CASE WHEN ?=1 THEN ? ELSE description END,price_minor=COALESCE(?,price_minor),currency=COALESCE(?,currency),duration_days=COALESCE(?,duration_days),is_active=COALESCE(?,is_active),sort_order=COALESCE(?,sort_order),updated_at=CURRENT_TIMESTAMP WHERE id=?")
      .bind(b.name===undefined?null:cleanText(b.name),b.description===undefined?0:1,b.description===null?null:cleanText(b.description,1000),b.priceMinor??null,b.currency===undefined?null:String(b.currency).toUpperCase(),b.durationDays??null,typeof b.isActive==="boolean"?(b.isActive?1:0):null,Number.isInteger(b.sortOrder)?Number(b.sortOrder):null,id).run();
    if(Array.isArray(b.channelIds)){
      if(!b.channelIds.every(Number.isInteger)||b.channelIds.length>5000)return reply({error:"channelIds must contain channel IDs"},400);
      const valid=await db.prepare("SELECT COUNT(*) AS count FROM channels WHERE id IN ("+b.channelIds.map(()=>"?").join(",")+")").bind(...b.channelIds).first<{count:number}>();
      if(b.channelIds.length && valid?.count!==b.channelIds.length)return reply({error:"One or more channels do not exist"},400);
      const ops=[db.prepare("DELETE FROM plan_channels WHERE plan_id=?").bind(id),...b.channelIds.map(channelId=>db.prepare("INSERT INTO plan_channels(plan_id,channel_id) VALUES(?,?)").bind(id,channelId))];
      await db.batch(ops);
    }
    return reply({updated:true});
  }
  if(planMatch&&request.method==="DELETE"){
    await db.prepare("UPDATE subscription_plans SET is_active=0,updated_at=CURRENT_TIMESTAMP WHERE id=?").bind(Number(planMatch[1])).run();
    return reply({deactivated:true,softDeleted:true});
  }
  if(path==="/api/admin/subscription-plans/reorder"&&request.method==="POST"){
    const b=await request.json() as {ids?:unknown};
    if(!Array.isArray(b.ids)||b.ids.length>1000||!b.ids.every(Number.isInteger))return reply({error:"ids must be an array of plan IDs"},400);
    const ops=b.ids.map((id,index)=>db.prepare("UPDATE subscription_plans SET sort_order=?,updated_at=CURRENT_TIMESTAMP WHERE id=?").bind(index,id));
    if(ops.length)await db.batch(ops);
    return reply({reordered:ops.length});
  }
  return reply({error:"Method not allowed"},405);
}
