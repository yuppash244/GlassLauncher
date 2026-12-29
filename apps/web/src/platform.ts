export type PlatformUser={id:string;username:string;created_at:string};
export type PlatformAuth={user:PlatformUser;access_token:string;token_type:string;expires_at:number};
export type PlatformChannel={id:string;name:string;owner_id:string;created_at:string};
export type PlatformMessage={id:string;channel_id:string;author_id:string;content:string;created_at:string;edited_at:string|null};
export type PlatformMessagePage={items:PlatformMessage[];next_offset:number|null};

const apiBase=(import.meta.env.VITE_RUSTCORD_API_URL as string|undefined)?.replace(/\/$/,"")||"http://127.0.0.1:8787";
let accessToken:string|null=null;
let currentUser:PlatformUser|null=null;

async function request<T>(path:string,init:RequestInit={}):Promise<T>{
 const headers=new Headers(init.headers);
 if(init.body)headers.set("Content-Type","application/json");
 if(accessToken)headers.set("Authorization",`Bearer ${accessToken}`);
 let response:Response;
 try{response=await fetch(apiBase+path,{...init,headers});}
 catch{throw new Error("Cannot reach the Rustcord API. Start rustcord-server and check VITE_RUSTCORD_API_URL.");}
 if(!response.ok){let message=`Rustcord API error (${response.status})`;try{const body=await response.json() as {error?:string};if(body.error)message=body.error;}catch{}throw new Error(message);}
 if(response.status===204)return undefined as T;
 return await response.json() as T;
}
export async function platformAuth(mode:"register"|"login",username:string,password:string){
 const auth=await request<PlatformAuth>(`/v1/auth/${mode}`,{method:"POST",body:JSON.stringify({username,password})});
 accessToken=auth.access_token;currentUser=auth.user;return auth.user;
}
export async function platformLogout(){
 try{if(accessToken)await request<void>("/v1/auth/logout",{method:"POST"});}
 finally{accessToken=null;currentUser=null;}
}
export function getPlatformUser(){return currentUser;}
export function getPlatformApiBase(){return apiBase;}
export async function platformListChannels(){return request<PlatformChannel[]>("/v1/channels");}
export async function platformCreateChannel(name:string){return request<PlatformChannel>("/v1/channels",{method:"POST",body:JSON.stringify({name})});}
export async function platformListChannelMembers(channelId:string){return request<PlatformUser[]>(`/v1/channels/${encodeURIComponent(channelId)}/members`);}
export async function platformAddChannelMember(channelId:string,username:string){return request<{user:PlatformUser}>(`/v1/channels/${encodeURIComponent(channelId)}/members`,{method:"POST",body:JSON.stringify({username})});}
export async function platformListMessages(channelId:string,offset=0,limit=50){
 return request<PlatformMessagePage>(`/v1/channels/${encodeURIComponent(channelId)}/messages?offset=${offset}&limit=${limit}`);
}
export async function platformSendMessage(channelId:string,content:string){
 return request<PlatformMessage>(`/v1/channels/${encodeURIComponent(channelId)}/messages`,{method:"POST",body:JSON.stringify({content})});
}


export type PlatformLiveStatus = "connecting" | "connected" | "disconnected";

export function connectPlatformChannel(
 channelId:string,
 onMessage:(message:PlatformMessage)=>void,
 onStatus:(status:PlatformLiveStatus)=>void,
 onResyncRequired:()=>void,
):()=>void {
 if(!accessToken)throw new Error("Sign in to connect to live channel updates.");
 const wsBase=apiBase.replace(/^http:/,"ws:").replace(/^https:/,"wss:");
 const socket=new WebSocket(`${wsBase}/v1/channels/${encodeURIComponent(channelId)}/ws`);
 onStatus("connecting");
 socket.addEventListener("open",()=>{
  if(!accessToken){socket.close();return;}
  socket.send(JSON.stringify({access_token:accessToken}));
 });
 socket.addEventListener("message",event=>{
  try{
   const frame=JSON.parse(String(event.data)) as {type?:string;message?:PlatformMessage};
   if(frame.type==="ready")onStatus("connected");
   else if(frame.type==="message"&&frame.message)onMessage(frame.message);
   else if(frame.type==="resync_required")onResyncRequired();
  }catch{
   // Ignore malformed frames; REST remains the recovery source.
  }
 });
 socket.addEventListener("close",()=>onStatus("disconnected"));
 socket.addEventListener("error",()=>onStatus("disconnected"));
 return ()=>socket.close();
}
