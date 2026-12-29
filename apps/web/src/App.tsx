import { memo, useEffect, useMemo, useState, type CSSProperties } from "react";
import { isTauri } from "@tauri-apps/api/core";
import { getNativeAppInfo, type RustcordAppInfo } from "./native";
import { beginDiscordLogin, finishDiscordLogin, getDiscordSession, disconnectDiscord, type DiscordProfile } from "./discord";
import { DiscordGuilds } from "./DiscordGuilds";
import { platformAuth, platformLogout, getPlatformUser, getPlatformApiBase, platformListChannels, platformCreateChannel, platformListChannelMembers, platformAddChannelMember, platformListMessages, platformSendMessage, connectPlatformChannel, type PlatformUser, type PlatformChannel, type PlatformMessage, type PlatformLiveStatus } from "./platform";
import { Activity, Bell, MessageCircle, ChevronDown, Compass, Hash, Headphones, Home, Image, Mic, MoreHorizontal, Plus, Search, Send, Settings, Shield, Smile, Sparkles, Users, UserPlus, Video, Volume2, X } from "lucide-react";

type Message={id:string|number;channel:string;name:string;time:string;text:string;avatar:string;color:string;mine?:boolean};
 type SavedPreferences={accent:string;appearance:string;glass:number;wallpaper:string};
 const PREFERENCES_KEY="rustcord.preferences.v1";
 const MESSAGES_KEY="rustcord.messages.v1";
 const readJson=<T,>(key:string,fallback:T):T=>{try{const value=localStorage.getItem(key);return value?JSON.parse(value) as T:fallback;}catch{return fallback;}};
const initial:Message[]=[
{id:1,channel:"general",name:"Shoyo",time:"7:34 PM",text:"Welcome to Rustcord! 🚀 A next-gen community experience, powered by Rust. 💜",avatar:"S",color:"#a855f7"},
{id:2,channel:"general",name:"Itachi",time:"7:36 PM",text:"This UI is absolutely beautiful. Can't wait to try the theme studio!",avatar:"I",color:"#fb456b"},
{id:3,channel:"general",name:"Miku",time:"7:38 PM",text:"We should make a community night this weekend ✨",avatar:"M",color:"#22c5d9"},
{id:4,channel:"general",name:"Zenith",time:"7:40 PM",text:"Voice rooms are going to be amazing.",avatar:"Z",color:"#8b5cf6"}];
const serverList=[{name:"Rustcord",letter:"R",color:"linear-gradient(145deg,#a855f7,#6024d6)"},{name:"Anime Hub",letter:"A",color:"linear-gradient(145deg,#ec4899,#8b2d91)"},{name:"Gamers",letter:"G",color:"linear-gradient(145deg,#0ea5e9,#1d4ed8)"},{name:"Design",letter:"D",color:"linear-gradient(145deg,#10b981,#047857)"}];
const channelList=[{title:"TEXT CHANNELS",items:["general","announcements","anime","gaming","development","media"]},{title:"VOICE CHANNELS",items:["Lounge","Gaming room","Study together"]}];
const palette=["#a855f7","#3b82f6","#06b6d4","#10b981","#f97316","#ec4899","#eab308"];
export default function App(){
 const [platformUser,setPlatformUser]=useState<PlatformUser|null>(()=>getPlatformUser());
 const [discordProfile,setDiscordProfile]=useState<DiscordProfile|null>(()=>getDiscordSession()?.user??null);
 const [discordStatus,setDiscordStatus]=useState<"idle"|"connecting"|"connected"|"error">(()=>getDiscordSession()?"connected":"idle");
 const [discordError,setDiscordError]=useState("");
 useEffect(()=>{const params=new URLSearchParams(window.location.search);if(!params.has("code")&&!params.has("error"))return;let active=true;setDiscordStatus("connecting");finishDiscordLogin(window.location.href).then(session=>{if(!active)return;setDiscordProfile(session.user);setDiscordStatus("connected");window.history.replaceState({},document.title,window.location.pathname);}).catch(error=>{if(!active)return;setDiscordStatus("error");setDiscordError(error instanceof Error?error.message:"Discord sign-in failed");window.history.replaceState({},document.title,window.location.pathname);});return()=>{active=false;};},[]);
 const [nativeInfo,setNativeInfo]=useState<RustcordAppInfo|null>(null);
 const [nativeState,setNativeState]=useState<"checking"|"browser"|"connected"|"error">("checking");
 useEffect(()=>{let active=true;if(!isTauri()){setNativeState("browser");return;}getNativeAppInfo().then(info=>{if(active){setNativeInfo(info);setNativeState("connected");}}).catch(()=>{if(active)setNativeState("error");});return ()=>{active=false;};},[]);
 const [platformChannels,setPlatformChannels]=useState<PlatformChannel[]>([]);
 const [platformMessages,setPlatformMessages]=useState<PlatformMessage[]>([]);
 const [platformError,setPlatformError]=useState("");
 const [platformBusy,setPlatformBusy]=useState(false);
 const [activePlatformChannelId,setActivePlatformChannelId]=useState<string|null>(null);
 const [platformMembers,setPlatformMembers]=useState<PlatformUser[]>([]);
 const [platformNotice,setPlatformNotice]=useState("");
 const [platformLiveStatus,setPlatformLiveStatus]=useState<PlatformLiveStatus>("disconnected");
 const activePlatformChannel=platformChannels.find(item=>item.id===activePlatformChannelId)??platformChannels[0]??null;
 const [view,setView]=useState("chat"),[channel,setChannel]=useState("general"),[draft,setDraft]=useState(""),[messages,setMessages]=useState<Message[]>(()=>readJson(MESSAGES_KEY,initial)),[accent,setAccent]=useState(()=>readJson<SavedPreferences>(PREFERENCES_KEY,{accent:"#a855f7",appearance:"dark",glass:70,wallpaper:"aurora"}).accent),[appearance,setAppearance]=useState(()=>readJson<SavedPreferences>(PREFERENCES_KEY,{accent:"#a855f7",appearance:"dark",glass:70,wallpaper:"aurora"}).appearance),[glass,setGlass]=useState(()=>readJson<SavedPreferences>(PREFERENCES_KEY,{accent:"#a855f7",appearance:"dark",glass:70,wallpaper:"aurora"}).glass),[wallpaper,setWallpaper]=useState(()=>readJson<SavedPreferences>(PREFERENCES_KEY,{accent:"#a855f7",appearance:"dark",glass:70,wallpaper:"aurora"}).wallpaper),[search,setSearch]=useState(""),[showMembers,setShowMembers]=useState(false),[mobilePanel,setMobilePanel]=useState<"channels"|"chat"|"members">("chat"),[muted,setMuted]=useState(false),[deafen,setDeafen]=useState(false);
 useEffect(()=>{localStorage.setItem(PREFERENCES_KEY,JSON.stringify({accent,appearance,glass,wallpaper} satisfies SavedPreferences));},[accent,appearance,glass,wallpaper]);
 useEffect(()=>{localStorage.setItem(MESSAGES_KEY,JSON.stringify(messages));},[messages]);
 useEffect(()=>{
  let active=true;
  if(!platformUser){setPlatformChannels([]);setPlatformMessages([]);setActivePlatformChannelId(null);setPlatformMembers([]);setPlatformError("");setPlatformNotice("");return;}
  setPlatformBusy(true);setPlatformError("");
  platformListChannels().then(async items=>{
   if(!active)return;
   let next=items;
   if(next.length===0){next=[await platformCreateChannel("general")];}
   if(!active)return;
   setPlatformChannels(next);
   setActivePlatformChannelId(current=>current&&next.some(item=>item.id===current)?current:next[0].id);setChannel(current=>next.some(item=>item.name===current)?current:next[0].name);
  }).catch(error=>{if(active)setPlatformError(error instanceof Error?error.message:"Could not load Rustcord channels.");}).finally(()=>{if(active)setPlatformBusy(false);});
  return()=>{active=false;};
 },[platformUser]);
 useEffect(()=>{
  if(!platformUser||!activePlatformChannel){
   setPlatformMessages([]);
   setPlatformLiveStatus("disconnected");
   return;
  }
  let active=true;
  let live=false;
  let pollTimer:number|undefined;
  let retryTimer:number|undefined;
  let disconnectSocket:(()=>void)|null=null;
  const load=()=>platformListMessages(activePlatformChannel.id,0,50).then(page=>{
   if(active){setPlatformMessages(page.items);setPlatformError("");}
  }).catch(error=>{
   if(active)setPlatformError(error instanceof Error?error.message:"Could not load messages.");
  });
  const startPolling=()=>{
   if(pollTimer===undefined)pollTimer=window.setInterval(()=>{void load();},15000);
  };
  const stopPolling=()=>{
   if(pollTimer!==undefined){window.clearInterval(pollTimer);pollTimer=undefined;}
  };
  const connect=()=>{
   if(!active)return;
   disconnectSocket?.();
   try{
    disconnectSocket=connectPlatformChannel(activePlatformChannel.id,message=>{
     if(!active)return;
     setPlatformMessages(current=>current.some(item=>item.id===message.id)?current:[...current,message].sort((a,b)=>a.created_at.localeCompare(b.created_at)));
    },status=>{
     if(!active)return;
     setPlatformLiveStatus(status);
     live=status==="connected";
     if(live){stopPolling();void load();}
     else startPolling();
    },()=>{void load();});
   }catch{
    setPlatformLiveStatus("disconnected");
    live=false;
    startPolling();
   }
  };
  void load();
  startPolling();
  connect();
  retryTimer=window.setInterval(()=>{if(active&&!live)connect();},10000);
  return()=>{
   active=false;
   disconnectSocket?.();
   stopPolling();
   if(retryTimer!==undefined)window.clearInterval(retryTimer);
  };
 },[platformUser,activePlatformChannel?.id]);

 useEffect(()=>{
  if(!platformUser||!activePlatformChannel){setPlatformMembers([]);return;}
  let active=true;
  setPlatformMembers([]);
  platformListChannelMembers(activePlatformChannel.id).then(items=>{if(active)setPlatformMembers(items);}).catch(error=>{
   if(active)setPlatformError(error instanceof Error?error.message:"Could not load channel members.");
  });
  return()=>{active=false;};
 },[platformUser,activePlatformChannel?.id]);

 const visibleMessages=platformUser&&activePlatformChannel?platformMessages.map(item=>({id:item.id,channel:activePlatformChannel.name,name:item.author_id===platformUser.id?"You":"Member",time:new Date(item.created_at).toLocaleTimeString([],{hour:"numeric",minute:"2-digit"}),text:item.content,avatar:item.author_id===platformUser.id?platformUser.username.slice(0,1).toUpperCase():"M",color:item.author_id===platformUser.id?accent:"#64748b",mine:item.author_id===platformUser.id})):messages;
 const filtered=useMemo(()=>visibleMessages.filter(m=>m.channel===channel&&(m.text.toLowerCase().includes(search.toLowerCase())||m.name.toLowerCase().includes(search.toLowerCase()))),[visibleMessages,search,channel]);
 const send=async()=>{const text=draft.trim();if(!text)return;if(platformUser&&activePlatformChannel){setDraft("");try{const sent=await platformSendMessage(activePlatformChannel.id,text);setPlatformMessages(v=>[...v.filter(item=>item.id!==sent.id),sent]);setPlatformError("");}catch(error){setDraft(text);setPlatformError(error instanceof Error?error.message:"Message could not be sent.");}return;}setMessages(v=>[...v,{id:Date.now(),channel,name:"You",time:"Just now",text,avatar:"Y",color:accent,mine:true}]);setDraft("");};
 const createChannel=async()=>{const name=window.prompt("New channel name")?.trim();if(!name||!platformUser)return;try{const created=await platformCreateChannel(name);setPlatformChannels(v=>[...v,created]);setActivePlatformChannelId(created.id);setChannel(created.name);setView("chat");setPlatformError("");}catch(error){setPlatformError(error instanceof Error?error.message:"Channel could not be created.");}};
 const inviteMember=async()=>{
  if(!platformUser||!activePlatformChannel)return;
  const username=window.prompt("Enter the Rustcord username to invite")?.trim();
  if(!username)return;
  setPlatformNotice("");setPlatformError("");
  try{
   const result=await platformAddChannelMember(activePlatformChannel.id,username);
   setPlatformMembers(current=>current.some(member=>member.id===result.user.id)?current:[...current,result.user].sort((a,b)=>a.username.localeCompare(b.username)));
   setPlatformNotice(`${result.user.username} was added to #${activePlatformChannel.name}.`);
  }catch(error){setPlatformError(error instanceof Error?error.message:"Could not add that member.");}
 };
 const themeStyle={"--accent":accent,"--glass":glass/100} as CSSProperties;
 return <main className={`app ${appearance} wall-${wallpaper}`} style={themeStyle}>
  <aside className="server-rail"><div className="brand-mark">R</div><div className="rail-line"/>{serverList.map((s,i)=><button key={s.name} title={s.name} className={i===0?"server-icon selected":"server-icon"} style={{background:s.color}}>{s.letter}</button>)}<button className="server-add"><Plus size={20}/></button><div className="rail-spacer"/><button className="rail-action"><Compass/></button><button className="rail-action"><DownloadIcon/></button></aside>
  <aside className={`channel-panel ${mobilePanel==="channels"?"mobile-show":""}`}>
   <button className="community-head"><span>Rustcord Community</span><ChevronDown size={17}/></button>
   <div className="community-status"><span className="online-dot"/> 2,481 members <span>·</span> 186 online</div>
   <DiscordGuilds connected={discordStatus==="connected"}/>
   <div className="channel-scroll">{platformUser?<section className="channel-group"><div className="group-title">YOUR TEXT CHANNELS<button onClick={createChannel} title="Create channel"><Plus size={14}/></button></div>{platformChannels.map(item=><button key={item.id} onClick={()=>{setActivePlatformChannelId(item.id);setChannel(item.name);setView("chat");setMobilePanel("chat");}} className={activePlatformChannel?.id===item.id?"channel-row active":"channel-row"}><Hash size={17}/><span>{item.name}</span></button>)}{platformBusy&&<small className="channel-loading">Loading channels…</small>}</section>:channelList.map(group=><section className="channel-group" key={group.title}><div className="group-title">{group.title}<button><Plus size={14}/></button></div>{group.items.map(item=><button key={item} onClick={()=>{setChannel(item);setView("chat");setMobilePanel("chat")}} className={channel===item?"channel-row active":"channel-row"}>{group.title.startsWith("VOICE")?<Volume2 size={17}/>:<Hash size={17}/>}<span>{item}</span>{item==="general"&&<i/>}</button>)}</section>)}
    <section className="channel-group"><div className="group-title">DIRECT MESSAGES<button onClick={()=>setView("messages")}><Plus size={14}/></button></div>{["Miku","Itachi","Zenith"].map((n,i)=><button className="dm-row" key={n} onClick={()=>{setView("messages");setMobilePanel("chat")}}><span className={`dm-avatar dm-${i}`}>{n[0]}</span><span>{n}</span><i/></button>)}</section>
   </div>
   <div className="user-card"><div className="user-avatar">Y<span/></div><div className="user-info"><b>Yupp</b><small>Online</small></div><button onClick={()=>setMuted(!muted)} title="Mute"><Mic size={17} className={muted?"dim":""}/></button><button onClick={()=>setDeafen(!deafen)} title="Deafen"><Headphones size={17} className={deafen?"dim":""}/></button><button onClick={()=>setView("settings")} title="Settings"><Settings size={17}/></button></div>
  </aside>
  <section className={`main-panel ${mobilePanel==="chat"?"mobile-show":""}`}>
   <header className="topbar"><div className="mobile-brand">RUSTCORD</div><div className="crumb"><Hash size={18}/><b>{view==="chat"?channel:view==="messages"?"Direct messages":view==="settings"?"Settings":view==="themes"?"Theme Studio":view}</b><span className="crumb-divider"/> <span>{view==="chat"?"A place to talk and hang out": "Your space, your way"}</span></div><div className="top-tools"><button className="discord-connect" onClick={()=>{if(discordProfile){disconnectDiscord();setDiscordProfile(null);setDiscordStatus("idle");setDiscordError("");return;}setDiscordError("");setDiscordStatus("connecting");beginDiscordLogin().catch(error=>{setDiscordStatus("error");setDiscordError(error instanceof Error?error.message:"Unable to start Discord login");});}}>{discordProfile?(discordProfile.global_name||discordProfile.username)+" · Disconnect":discordStatus==="connecting"?"Connecting…":"Connect Discord"}</button><button className="account-connect" onClick={()=>setView("account")}>{platformUser?platformUser.username:"Rustcord Account"}</button><span className={`runtime-pill ${nativeState}`} title={nativeInfo?`${nativeInfo.name} ${nativeInfo.version} · ${nativeInfo.platform}`:"Runtime environment"}><i/>{nativeState==="connected"?"Native":nativeState==="browser"?"Web":nativeState==="error"?"Bridge error":"Checking"}</span><label className="search-box"><Search size={15}/><input placeholder="Search" value={search} onChange={e=>setSearch(e.target.value)}/><kbd>⌘ K</kbd></label><button><Bell size={18}/></button><button onClick={()=>setShowMembers(!showMembers)}><Users size={18}/></button></div></header>
   {view==="account"?<AccountPanel user={platformUser} onUserChange={setPlatformUser}/>:view==="settings"||view==="themes"?<div className="settings-page"><div className="settings-heading"><span className="eyebrow">PERSONALIZE YOUR SPACE</span><h1>{view==="themes"?"Theme Studio":"Settings"}</h1><p>Make Rustcord feel like yours. Changes preview instantly.</p></div><div className="settings-layout"><nav className="settings-nav"><button className="active"><Sparkles size={17}/> Appearance</button><button onClick={()=>setView("account")}><Users size={17}/> Account</button><button><Shield size={17}/> Privacy & Safety</button><button><Bell size={17}/> Notifications</button></nav><div className="settings-content"><section className="setting-block"><h3>Appearance mode</h3><div className="mode-grid">{["dark","light","amoled"].map(m=><button className={appearance===m?"mode-card chosen":"mode-card"} onClick={()=>setAppearance(m)}><span className={`mode-preview ${m}`}/><b>{m==="amoled"?"AMOLED":m[0].toUpperCase()+m.slice(1)}</b></button>)}</div></section><section className="setting-block"><h3>Accent colour</h3><p>Choose the colour used for highlights and interactive elements.</p><div className="swatches">{palette.map(c=><button aria-label={c} className={accent===c?"swatch chosen":"swatch"} style={{background:c}} onClick={()=>setAccent(c)}/>)}</div></section><section className="setting-block"><h3>Glass intensity <strong>{glass}%</strong></h3><input className="range" type="range" min="0" max="100" value={glass} onChange={e=>setGlass(Number(e.target.value))}/><p>Controls the translucency of floating surfaces.</p></section><section className="setting-block"><h3>Background atmosphere</h3><div className="wall-options">{["aurora","nebula","plain"].map(w=><button className={wallpaper===w?"wall-option chosen":"wall-option"} onClick={()=>setWallpaper(w)}><span className={`wall-sample ${w}`}/>{w[0].toUpperCase()+w.slice(1)}</button>)}</div></section><section className="setting-block"><h3>Theme packages</h3><p>Theme import/export will be connected to the Rust theme engine in the next integration milestone.</p><button className="secondary-btn" onClick={()=>{const data={appearance,accent,glass,wallpaper};const blob=new Blob([JSON.stringify(data,null,2)],{type:"application/json"});const a=document.createElement("a");a.href=URL.createObjectURL(blob);a.download="rustcord-theme.json";a.click();URL.revokeObjectURL(a.href)}}>Export current theme</button></section></div></div></div>:view==="messages"?<div className="dm-page"><div className="dm-title"><h1>Direct messages</h1><p>Your conversations in one place.</p></div>{["Miku","Itachi","Zenith"].map((n,i)=><button className="dm-card"><span className={`dm-avatar dm-${i}`}>{n[0]}</span><span><b>{n}</b><small>{["Are we still on for tonight?","Sent you a new design!","Voice chat later?"][i]}</small></span><small>Now</small></button>)}</div>:<><div className="chat-heading"><div><span className="eyebrow">{platformUser?"RUSTCORD / YOUR CHANNEL":"COMMUNITY / TEXT CHANNEL"}</span><h1><Hash size={23}/>{channel}</h1><p>Welcome to #{channel} — be kind, have fun, and make yourself at home.</p>{platformUser?<span className="preview-status"><i/> {platformLiveStatus==="connected"?"RUSTCORD LIVE DATA · WEBSOCKET":platformLiveStatus==="connecting"?"RUSTCORD · CONNECTING LIVE UPDATES":"RUSTCORD · POLLING FALLBACK"}</span>:<span className="preview-status"><i/> LOCAL PREVIEW · NOT CONNECTED TO DISCORD MESSAGES</span>}</div><div className="heading-actions"><button><Bell size={18}/></button><button><Search size={18}/></button>{platformUser&&activePlatformChannel&&<button onClick={inviteMember} title="Invite by Rustcord username"><UserPlus size={18}/></button>}<button onClick={()=>setShowMembers(!showMembers)} title="Show members"><Users size={18}/></button><button><MoreHorizontal size={18}/></button></div></div><div className="chat-content"><div className="messages-area"><div className="welcome-card"><div className="welcome-icon"><Hash size={25}/></div><h2>Welcome to #{channel}</h2><p>{platformUser?"Messages are stored by your Rustcord server.":"This is the beginning of the conversation. Say hello 👋"}</p></div>{filtered.map(m=><MessageItem key={m.id} message={m}/>)}</div>{showMembers&&<aside className="members-panel"><h3>Members — {platformUser?platformMembers.length:4}</h3>{platformUser?platformMembers.map(member=><div className="member-row" key={member.id}><span className="member-avatar">{member.username[0].toUpperCase()}</span><span>{member.username}</span>{member.id===activePlatformChannel?.owner_id&&<small className="member-role">OWNER</small>}</div>):["Yupp","Shoyo","Itachi","Miku"].map(n=><div className="member-row" key={n}><span className="member-avatar">{n[0]}</span><span>{n}</span><i/></div>)}</aside>}</div><form className="composer" onSubmit={e=>{e.preventDefault();send()}}><button type="button"><Plus/></button><input value={draft} onChange={e=>setDraft(e.target.value)} placeholder={`Message #${channel}`} disabled={!!platformUser&&!activePlatformChannel}/><button type="button"><Image/></button><button type="button"><Smile/></button><button className="send-btn" type="submit"><Send size={18}/></button></form></>}
   {discordError&&<div className="discord-error" role="status">{discordError}</div>}{platformError&&<div className="discord-error" role="status">{platformError}</div>}{platformNotice&&<div className="platform-notice" role="status">{platformNotice}</div>}<div className="mobile-tabs"><button onClick={()=>setMobilePanel("channels")}><Home/>Servers</button><button onClick={()=>setView("messages")}><MessageCircle/>Chats</button><button onClick={()=>setView("themes")}><Sparkles/>Themes</button><button onClick={()=>setView("settings")}><Settings/>Settings</button></div>
  </section>
 </main>
}
function DownloadIcon(){return <Activity/>}


const MessageItem=memo(function MessageItem({message}:{message:Message}){return <article className="message"><div className="message-avatar" style={{background:message.color}}>{message.avatar}</div><div className="message-body"><div className="message-meta"><b>{message.name}</b><time>{message.time}</time></div><p>{message.text}</p></div></article>;});

function AccountPanel({user,onUserChange}:{user:PlatformUser|null;onUserChange:(user:PlatformUser|null)=>void}){
 const [mode,setMode]=useState<"login"|"register">("register");
 const [username,setUsername]=useState("");
 const [password,setPassword]=useState("");
 const [busy,setBusy]=useState(false);
 const [error,setError]=useState("");
 const [notice,setNotice]=useState("");
 const submit=async(e:React.FormEvent)=>{e.preventDefault();setBusy(true);setError("");setNotice("");try{const next=await platformAuth(mode,username.trim(),password);onUserChange(next);setNotice("Signed in successfully.");setPassword("");}catch(err){setError(err instanceof Error?err.message:"Authentication failed.");}finally{setBusy(false);}};
 const logout=async()=>{setBusy(true);setError("");try{await platformLogout();onUserChange(null);setNotice("You have signed out.");}catch(err){setError(err instanceof Error?err.message:"Could not sign out.");}finally{setBusy(false);}};
 return <div className="settings-page account-page"><div className="settings-heading"><span className="eyebrow">YOUR RUSTCORD IDENTITY</span><h1>Account</h1><p>Create a Rustcord account to use Rustcord-owned communities and messages.</p></div><div className="account-card">{user?<><div className="account-avatar">{user.username.slice(0,1).toUpperCase()}</div><h2>{user.username}</h2><p>Signed in to your Rustcord account.</p><small>Account ID: {user.id}</small><button className="secondary-btn" disabled={busy} onClick={logout}>{busy?"Signing out…":"Sign out"}</button></>:<><div className="account-switch"><button className={mode==="register"?"selected":""} onClick={()=>{setMode("register");setError("");}}>Create account</button><button className={mode==="login"?"selected":""} onClick={()=>{setMode("login");setError("");}}>Sign in</button></div><form className="account-form" onSubmit={submit}><label>Username</label><input autoComplete="username" minLength={3} maxLength={24} value={username} onChange={e=>setUsername(e.target.value)} placeholder="3–24 letters, numbers or _" required/><label>Password</label><input autoComplete={mode==="register"?"new-password":"current-password"} type="password" minLength={mode==="register"?10:1} maxLength={128} value={password} onChange={e=>setPassword(e.target.value)} placeholder={mode==="register"?"At least 10 characters":"Your password"} required/><button className="primary-btn" disabled={busy}>{busy?"Please wait…":mode==="register"?"Create Rustcord account":"Sign in"}</button></form><small>API: {getPlatformApiBase()}</small></>}{error&&<p className="account-error" role="alert">{error}</p>}{notice&&<p className="account-notice" role="status">{notice}</p>}</div><p className="account-disclaimer">This is a separate Rustcord account, not a Discord login. Discord OAuth remains a separate, limited integration.</p></div>;
}
