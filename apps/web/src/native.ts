import { invoke } from "@tauri-apps/api/core";

export type RustcordAppInfo = {
  name: string;
  version: string;
  platform: string;
};

/** Returns native host metadata when running inside Tauri. */
export async function getNativeAppInfo(): Promise<RustcordAppInfo> {
  return invoke<RustcordAppInfo>("get_app_info");
}
