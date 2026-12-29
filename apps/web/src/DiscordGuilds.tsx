import { useEffect, useState } from "react";
import { fetchDiscordGuilds, type DiscordGuild } from "./discord";

type Props={connected:boolean};

export function DiscordGuilds({connected}:Props){
  const [guilds,setGuilds]=useState<DiscordGuild[]>([]);
  const [status,setStatus]=useState<"idle"|"loading"|"ready"|"error">("idle");
  const [error,setError]=useState("");
  useEffect(()=>{
    let active=true;
    if(!connected){setGuilds([]);setStatus("idle");return;}
    setStatus("loading");setError("");
    fetchDiscordGuilds().then(items=>{if(active){setGuilds(items);setStatus("ready");}})
      .catch(reason=>{if(active){setError(reason instanceof Error?reason.message:"Unable to load Discord servers.");setStatus("error");}});
    return ()=>{active=false;};
  },[connected]);
  if(!connected)return null;
  return <section className="discord-guilds">
    <div className="discord-guilds-heading">YOUR DISCORD SERVERS <span>{status==="ready"?guilds.length:status==="loading"?"…":""}</span></div>
    {status==="loading"&&<p className="discord-guilds-note">Loading your servers…</p>}
    {status==="error"&&<p className="discord-guilds-note discord-guilds-error">{error}</p>}
    {status==="ready"&&guilds.length===0&&<p className="discord-guilds-note">No servers were returned for this account.</p>}
    {status==="ready"&&guilds.slice(0,8).map(guild=><div className="discord-guild-row" key={guild.id}>
      <span className="discord-guild-avatar">{guild.icon?"":guild.name.slice(0,1).toUpperCase()}</span>
      <span title={guild.name}>{guild.name}</span>
    </div>)}
    {status==="ready"&&guilds.length>8&&<p className="discord-guilds-note">Showing 8 of {guilds.length} servers.</p>}
  </section>;
}
