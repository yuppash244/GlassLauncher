export type DiscordProfile={id:string;username:string;global_name:string|null;avatar:string|null};
export type DiscordSession={user:DiscordProfile;accessToken:string;expiresAt:number;scope:string};
const verifierKey="rustcord.discord.pkce.verifier";
const stateKey="rustcord.discord.oauth.state";
let session:DiscordSession|null=null;
const clientId=import.meta.env.VITE_DISCORD_CLIENT_ID as string|undefined;
const redirectUri=import.meta.env.VITE_DISCORD_REDIRECT_URI as string|undefined;
function requireConfig(){if(!clientId||!redirectUri)throw new Error("Discord sign-in is not configured yet. Add VITE_DISCORD_CLIENT_ID and VITE_DISCORD_REDIRECT_URI to apps/web/.env.local.");}
function base64Url(bytes:Uint8Array){let binary="";bytes.forEach(byte=>binary+=String.fromCharCode(byte));return btoa(binary).replace(/\+/g,"-").replace(/\//g,"_").replace(/=+$/,"");}
async function sha256(value:string){return base64Url(new Uint8Array(await crypto.subtle.digest("SHA-256",new TextEncoder().encode(value))));}
export async function beginDiscordLogin(){requireConfig();if(!window.isSecureContext||!crypto.subtle)throw new Error("Discord sign-in requires a secure context (HTTPS or localhost).");const random=(length:number)=>{const bytes=crypto.getRandomValues(new Uint8Array(length));return base64Url(bytes);};const verifier=random(64);const state=random(32);sessionStorage.setItem(verifierKey,verifier);sessionStorage.setItem(stateKey,state);const challenge=await sha256(verifier);const url=new URL("https://discord.com/oauth2/authorize");url.searchParams.set("response_type","code");url.searchParams.set("client_id",clientId!);url.searchParams.set("redirect_uri",redirectUri!);url.searchParams.set("scope","identify guilds");url.searchParams.set("state",state);url.searchParams.set("code_challenge",challenge);url.searchParams.set("code_challenge_method","S256");window.location.assign(url.toString());}
export async function finishDiscordLogin(callbackUrl:string):Promise<DiscordSession>{requireConfig();const url=new URL(callbackUrl);const returnedState=url.searchParams.get("state");const expectedState=sessionStorage.getItem(stateKey);const verifier=sessionStorage.getItem(verifierKey);const code=url.searchParams.get("code");const oauthError=url.searchParams.get("error");sessionStorage.removeItem(stateKey);sessionStorage.removeItem(verifierKey);if(oauthError)throw new Error(url.searchParams.get("error_description")||oauthError);if(!returnedState||!expectedState||returnedState!==expectedState)throw new Error("Discord sign-in state did not match. Please try again.");const issuer=url.searchParams.get("iss");if(issuer&&issuer!=="https://discord.com")throw new Error("Unexpected OAuth issuer.");if(!code||!verifier)throw new Error("Discord did not return a valid authorization code.");const body=new URLSearchParams({grant_type:"authorization_code",code,redirect_uri:redirectUri!,client_id:clientId!,code_verifier:verifier});const tokenResponse=await fetch("https://discord.com/api/v10/oauth2/token",{method:"POST",headers:{"Content-Type":"application/x-www-form-urlencoded"},body});if(!tokenResponse.ok)throw new Error("Discord token exchange failed ("+tokenResponse.status+"). Check the registered redirect URI and public-client settings.");const token=await tokenResponse.json() as {access_token:string;expires_in:number;scope:string};const me=await fetch("https://discord.com/api/v10/users/@me",{headers:{Authorization:"Bearer "+token.access_token}});if(!me.ok)throw new Error("Discord authorized the app, but profile loading failed ("+me.status+").");session={user:await me.json() as DiscordProfile,accessToken:token.access_token,expiresAt:Date.now()+token.expires_in*1000,scope:token.scope};return session;}
export function getDiscordSession(){if(session&&session.expiresAt>Date.now())return session;session=null;return null;}


export type DiscordGuild={id:string;name:string;icon:string|null;owner:boolean};

export async function fetchDiscordGuilds():Promise<DiscordGuild[]>{
  if(!session||session.expiresAt<=Date.now())throw new Error("Your Discord session has expired. Connect Discord again.");
  if(!session.scope.split(" ").includes("guilds"))throw new Error("Reconnect Discord and approve the guilds permission to load your servers.");
  const response=await fetch("https://discord.com/api/v10/users/@me/guilds",{headers:{Authorization:"Bearer "+session.accessToken}});
  if(!response.ok)throw new Error("Could not load Discord servers ("+response.status+").");
  return await response.json() as DiscordGuild[];
}

export function disconnectDiscord(){session=null;}
