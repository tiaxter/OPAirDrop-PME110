import {t} from './text';
export type Toggle='on'|'off';
export type Scope='auto'|'same149';
export type Profile='fast'|'vht'|'on'|'off';
export type ShareMode='quickshare'|'oshare'|'both';
export type Wifi5gMode='coexist'|'disconnect5g';
const shareModes:ShareMode[]=['quickshare','oshare','both'];
const wifi5gModes:Wifi5gMode[]=['coexist','disconnect5g'];
export interface Config {coexist:Toggle;scope:Scope;profile:Profile;autostart:Toggle}
export interface Status extends Config {
 kernel?:string;
 expected_kernel?:string;
 mosey_version?:string;
 expected_mosey?:string;
 mosey_supported?:Toggle;
 supported_mosey?:string;
 last_error?:string;
 follow_oshare?:Toggle;
 visibility?:'closed'|'contacts'|'everyone'|'unknown';
 share_mode:ShareMode;share_mode_active:ShareMode;wifi5g_mode?:Wifi5gMode;fast_send?:Toggle;screen_pause?:Toggle;coexist_requested?:Toggle;coexist_reason?:string;version:string;airdrop_name:string;airdrop_name_default:string;airdrop_name_custom:string;receive_directory:string;ready:Toggle;editable:Toggle;session:Toggle;frequency:string;channel:string;network:string;radio:string;matcher:string;pending:string;phy:string;mcs:string;nss:string;batch:string;collect:string;callback:Toggle;awdl:string;quickshare:string;oshare:string}
const allowed={coexist:['on'],scope:['auto'],profile:['fast','vht','on','off'],autostart:['on','off']};
export class ApiError extends Error {constructor(public code:number,message:string){super(message)}}
const command='/system/bin/sh /data/adb/modules/opairshare_pme110/bin/settings.sh';
const historyCommand='/system/bin/sh /data/adb/modules/opairshare_pme110/bin/speed-history.sh status';
let serial=0;
export function validate(config:Config):void {for(const k of Object.keys(allowed) as (keyof Config)[]) if(!allowed[k].includes(config[k]))throw new ApiError(2,t('err_failed'));}
export function nameHex(value:string):string {
 if([...value].length>64||[...value].some(c=>{const n=c.codePointAt(0)!;return n<32||(n>=127&&n<=159)||n===0x2028||n===0x2029||(n>=0xd800&&n<=0xdfff);}))throw new ApiError(2,t('err_name'));
 return [...new TextEncoder().encode(value)].map(b=>b.toString(16).padStart(2,'0')).join('');
}
export function directoryHex(path:string):string {
 if(!path)return '';
 const bytes=new TextEncoder().encode(path),parts=path.split('/');
 if(bytes.length>512||!['Download','Documents'].includes(parts[0]!)||/[\u0000-\u001f\u007f-\u009f\u2028\u2029\ud800-\udfff]/u.test(path)||parts.some(p=>!p||p.startsWith('.')||p.endsWith('.')||p!==p.trim()||/[<>:"\\|?*]/.test(p)||new TextEncoder().encode(p).length>200))throw new ApiError(2,t('err_dir'));
 return [...bytes].map(b=>b.toString(16).padStart(2,'0')).join('');
}
export function configOf(s:Config & {coexist_requested?:Toggle}):Config{return {coexist:s.coexist_requested??s.coexist,scope:s.scope,profile:s.profile,autostart:s.autostart};}
export function equal(a:Config,b:Config):boolean{return Object.keys(allowed).every(k=>a[k as keyof Config]===b[k as keyof Config]);}
function parseStatus(text:string):Status {
 let data;try{data=JSON.parse(text)}catch{throw new ApiError(-3,t('err_reply'))}
 if(!data||typeof data!=='object')throw new ApiError(-3,t('err_reply'));
 validate(configOf(data));
 if(!shareModes.includes(data.share_mode)||!shareModes.includes(data.share_mode_active))throw new ApiError(-3,t('err_reply'));
 if(['airdrop_name','airdrop_name_default','airdrop_name_custom'].some(k=>typeof data[k]!=='string'))throw new ApiError(-3,t('err_reply'));
 if(typeof data.receive_directory!=='string')throw new ApiError(-3,t('err_reply'));
 return data;
}
async function exec(args:string):Promise<string>{
 const bridge=(window as any).ksu;
 if(typeof bridge?.exec!=='function')throw new ApiError(-1,t('err_host'));
 return new Promise((resolve,reject)=>{
  const key=`opairshare_miuix_${Date.now()}_${serial++}`;
  const timer=setTimeout(()=>{delete (window as any)[key];reject(new ApiError(-2,t('err_saved')));},20000);
  (window as any)[key]=(errno:number,stdout:string,stderr:string)=>{clearTimeout(timer);delete (window as any)[key];if(errno!==0)reject(new ApiError(errno,stderr||stdout||t('err_failed')));else resolve(stdout);};
  try{bridge.exec(args==='history'?historyCommand:`${command} ${args}`,'{}',key);}catch(e){clearTimeout(timer);delete (window as any)[key];reject(e);}
 });
}
export const API={
 async status():Promise<Status>{return parseStatus(await exec('status'));},
 async followOShare(enabled:boolean):Promise<Status>{
  const value=enabled?'on':'off';
  const actual=parseStatus(await exec('follow-oshare '+value));
  if(actual.follow_oshare!==value)throw new ApiError(-4,t('err_saved'));
  return actual;
 },
 async saveShareMode(mode:ShareMode):Promise<Status>{if(!shareModes.includes(mode))throw new ApiError(2,t('err_failed'));const actual=parseStatus(await exec(`share-mode ${mode}`));if(actual.share_mode!==mode)throw new ApiError(-4,t('err_saved'));return actual;},
 async saveWifi5gMode(mode:Wifi5gMode):Promise<Status>{if(!wifi5gModes.includes(mode))throw new ApiError(2,t('err_failed'));const actual=parseStatus(await exec(`wifi5g-mode ${mode}`));if(actual.wifi5g_mode!==mode)throw new ApiError(-4,t('err_saved'));return actual;},
 async saveFastSend(enabled:boolean):Promise<Status>{const value=enabled?'on':'off';const actual=parseStatus(await exec(`fast-send ${value}`));if(actual.fast_send!==value)throw new ApiError(-4,t('err_saved'));return actual;},
 async saveScreenPause(enabled:boolean):Promise<Status>{const value=enabled?'on':'off';const actual=parseStatus(await exec(`screen-pause ${value}`));if(actual.screen_pause!==value)throw new ApiError(-4,t('err_saved'));return actual;},
 async save(config:Config):Promise<Status>{validate(config);const actual=parseStatus(await exec(`apply ${config.coexist} ${config.scope} ${config.profile} ${config.autostart}`));if(!equal(configOf(actual),config))throw new ApiError(-4,t('err_saved'));return actual;},
 async saveName(value:string):Promise<Status>{const name=value.trim();const hex=nameHex(name);const actual=parseStatus(await exec(hex?`name-set ${hex}`:'name-reset'));if(actual.airdrop_name_custom!==name)throw new ApiError(-4,t('err_saved'));return actual;},
 async saveDirectory(value:string):Promise<Status>{const path=value.trim();const hex=directoryHex(path);const actual=parseStatus(await exec(hex?`receive-directory-set ${hex}`:'receive-directory-reset'));if(actual.receive_directory!==path)throw new ApiError(-4,t('err_saved'));return actual;},
 async history():Promise<HistoryData>{const value=JSON.parse(await exec('history'));if(!Array.isArray(value.history)||!value.live)throw new ApiError(-5,t('err_reply'));return value;},
 async exportLogs(summary=false):Promise<string>{const data=JSON.parse(await exec(summary?'export-summary':'export-logs'));if(typeof data.path!=='string'||!data.path.startsWith('/sdcard/Download/OPAirShare/'))throw new ApiError(-6,t('err_reply'));return data.path;},
 logs():Promise<string>{return exec('logs');}
};

export interface SpeedRecord {id:string;started_at:number;duration_s:number;sent_bytes:number;received_bytes:number;peak_tx_bps:number;peak_rx_bps:number;average_tx_bps:number;average_rx_bps:number;tx_bps:number;rx_bps:number;state:string;kind:string}
export interface Counters {index:number; uptime:number; tx:number; rx:number}
export interface HistoryData {counters?:Counters|null;recorder:Toggle;live:Partial<SpeedRecord>;history:SpeedRecord[]}
