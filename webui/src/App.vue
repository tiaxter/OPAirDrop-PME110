<script setup lang="ts">
import {ref,computed,watch,onMounted,onBeforeUnmount} from 'vue';
import {MiuixSnackbarHost,MiuixSwitchPreference,MiuixScrollArea,MiuixIcon,MiuixNavigationBar,MiuixTopAppBar,MiuixIconButton,MiuixButton,MiuixCard,MiuixSmallTitle,MiuixText,MiuixInput,MiuixBasicComponent,MiuixRadioButtonPreference,showSnackbar} from 'miuix-vue';
import {ScreenMirroring,Settings} from 'miuix-vue/icons';
import {API,type Status,type HistoryData,type SpeedRecord,type ShareMode,type Wifi5gMode,type Counters} from './api';
import {t,locale,chinese,type TextKey} from './text';
import AboutView from './components/AboutView.vue';
import LicensesView from './components/LicensesView.vue';
const tab=ref(0),state=ref<Status|null>(null),busy=ref(false),error=ref(''),updated=ref('');
let statusEpoch=0,lastStatusAt=0;
let statusRequest:Promise<boolean>|null=null,historyRequest:Promise<boolean>|null=null;
const manualBusy=ref(false);
const history=ref<HistoryData|null>(null);
const navItems=[{label:t('status')},{label:t('settings')}];
const icons=[ScreenMirroring,Settings];
const settingsView=ref<'main'|'about'|'logs'|'name'|'directory'|'sharing'|'wifi5g'|'licenses'>('main'),logs=ref(''),logBusy=ref(false),exportBusy=ref(false),exportedPath=ref('');
const shareModeNames:Record<ShareMode,string>={quickshare:'Quick Share',oshare:'OShare',both:t('both')};
const shareModeOptions:{value:ShareMode;title:string;summary:string}[]=[
 {value:'quickshare',title:shareModeNames.quickshare,summary:t('qs_sum')},
 {value:'oshare',title:shareModeNames.oshare,summary:t('os_sum')},
 {value:'both',title:shareModeNames.both,summary:t('both_sum')},
];
const wifi5gModeNames:Record<Wifi5gMode,string>={coexist:t('keep'),disconnect5g:t('pause')};
const wifi5gModeOptions:{value:Wifi5gMode;title:string;summary:string}[]=[
 {value:'coexist',title:wifi5gModeNames.coexist,summary:t('keep_sum')},
 {value:'disconnect5g',title:wifi5gModeNames.disconnect5g,summary:t('pause_sum')},
];
const currentWifi5gMode=computed<Wifi5gMode>(()=>state.value?.wifi5g_mode==='coexist'?'coexist':'disconnect5g');
// The isolates keep the channel readable in right-to-left languages.
const channelLabel=computed(()=>{
 const ch=state.value?.channel;
 if(ch==='149'||ch==='44')return `\u20665 GHz · ${ch}\u2069 (${t('fast')})`;
 if(ch==='6')return `\u20662.4 GHz · 6\u2069 (${t('shared')})`;
 return ch||t('standby');
});
const oshareEnabled=computed(()=>state.value?.share_mode_active!=='quickshare');
const shareModeSummary=computed(()=>!state.value?t('loading'):state.value.share_mode===state.value.share_mode_active?shareModeNames[state.value.share_mode]:t('pending',shareModeNames[state.value.share_mode],shareModeNames[state.value.share_mode_active]));
const nameDraft=ref('');
const directoryDraft=ref('');
const nameLength=computed(()=>[...nameDraft.value.trim()].length);
const pageTitles:Record<typeof settingsView.value,TextKey>={main:'settings',about:'about',licenses:'licenses',logs:'logs',name:'name',directory:'folder',sharing:'sharing',wifi5g:'wifi'};
const pageTitle=computed(()=>tab.value===0?'AirDrop':t(pageTitles[settingsView.value]));
const visibilityNames={closed:t('closed'),contacts:t('contacts'),everyone:t('everyone'),unknown:t('unknown')};
const compatibilityIssues=computed(()=>{
 const data=state.value;
 const issues:string[]=[];
 if(data?.last_error){
  // The guard writes "[time] [CODE] message", with the message in Chinese.
  const code=/^\[[^\]]*\] \[([A-Z_]+)\]/.exec(data.last_error)?.[1];
  issues.push(chinese||!code?data.last_error:t('issue_stopped',code));
 }
 if(data?.expected_kernel&&data.kernel!==data.expected_kernel)issues.push(t('issue_kernel',data.kernel||t('unknown'),data.expected_kernel));
 if(data?.mosey_supported==='off')issues.push(t('issue_mosey',data.mosey_version||t('unknown'),data.supported_mosey||'27391 60715 90343'));
 else if(!data?.mosey_supported&&data?.expected_mosey&&data.mosey_version!==data.expected_mosey)issues.push(t('issue_mosey',data.mosey_version||t('unknown'),data.expected_mosey));
 return issues;
});
const linkRate=ref<{tx:number;rx:number}|null>(null);
function updateRate(previous?:Counters|null,current?:Counters|null){
 linkRate.value=null;
 if(!previous||!current||current.index!==previous.index)return;
 const elapsed=current.uptime-previous.uptime;
 const tx=current.tx-previous.tx;
 const rx=current.rx-previous.rx;
 if(elapsed>0&&elapsed<=3&&tx>=0&&rx>=0)linkRate.value={tx:tx/elapsed,rx:rx/elapsed};
}
const live=computed(()=>history.value?.live);
const recorderOn=computed(()=>history.value?.recorder==='on');
const recording=computed(()=>recorderOn.value&&live.value?.state==='recording');
const records=computed(()=>{
 const completed=[...(history.value?.history??[])].reverse(),current=live.value;
 if(current?.state==='recording'&&current.id&&!completed.some(r=>r.id===current.id)&&(current.kind==='transfer'||(current.sent_bytes??0)+(current.received_bytes??0)>=65536))return [current as SpeedRecord,...completed];
 return completed;
});
const serviceNames:Record<string,string>={running:t('running'),stopped:t('stopped'),idle:t('stopped'),not_installed:t('missing')};
function speed(value=0){return (value/1000000).toFixed(2);}
function peak(value:number,average:number){return value<average?'≥ '+speed(average):speed(value);}
function size(value=0){return value>=1e9?(value/1e9).toFixed(2)+' GB':value>=1e6?(value/1e6).toFixed(2)+' MB':(value/1000).toFixed(1)+' KB';}
function time(epoch:number){return new Date(epoch*1000).toLocaleString(locale);}
function acceptStatus(value:Status){state.value=value;lastStatusAt=Date.now();updated.value=new Date(lastStatusAt).toLocaleTimeString(locale);}
function refresh(force=true):Promise<boolean>{
 if(statusRequest)return statusRequest;
 if(busy.value||(!force&&Date.now()-lastStatusAt<2000))return Promise.resolve(false);
 const epoch=statusEpoch;
 statusRequest=(async()=>{try{const value=await API.status();if(epoch!==statusEpoch)return false;acceptStatus(value);return true;}catch(e){if(epoch===statusEpoch)error.value=e instanceof Error?e.message:String(e);return false;}finally{statusRequest=null;}})();
 return statusRequest;
}
function refreshHistory():Promise<boolean>{
 if(historyRequest)return historyRequest;
 historyRequest=(async()=>{
  try{
   const data=await API.history();
   updateRate(history.value?.counters,data.counters);
   history.value=data;
   return true;
  }catch(e){
   history.value=null;
   linkRate.value=null;
   error.value=e instanceof Error?e.message:String(e);
   return false;
  }finally{historyRequest=null;}
 })();
 return historyRequest;
}
async function manualRefresh(){
 if(busy.value||manualBusy.value)return;
 manualBusy.value=true;error.value='';
 try{
  if(tab.value===1&&settingsView.value==='logs'){const ok=await readLogs();showSnackbar({message:t(ok?'refreshed':'refresh_failed')});return;}
  // Finish any automatic reads first, then explicitly fetch a fresh snapshot.
  await Promise.all([statusRequest,historyRequest]);error.value='';
  const results=await Promise.all(tab.value===0?[refresh(),refreshHistory()]:[refresh()]);
  showSnackbar({message:results.every(Boolean)?t('refreshed'):error.value||t('refresh_failed')});
 }finally{manualBusy.value=false;}
}
let timer:ReturnType<typeof setInterval>|undefined;
watch(tab,next=>{settingsView.value='main';refresh(false);if(next===0)refreshHistory();});
function poll(){if(document.hidden||manualBusy.value)return;if(tab.value===0)refreshHistory();if(tab.value===0||settingsView.value==='main'||settingsView.value==='sharing'||settingsView.value==='wifi5g')refresh(false);}
onMounted(()=>{poll();document.addEventListener('visibilitychange',poll);timer=setInterval(poll,500);});
async function readLogs(){if(logBusy.value)return false;logBusy.value=true;try{logs.value=await API.logs()||t('empty');return true;}catch(e){logs.value=e instanceof Error?e.message:String(e);return false;}finally{logBusy.value=false;}}
async function changeVisibility(enabled:boolean){
 if(busy.value||!state.value)return;
 busy.value=true;
 statusEpoch++;
 error.value='';
 try{acceptStatus(await API.followOShare(enabled));}
 catch(e){error.value=e instanceof Error?e.message:String(e);showSnackbar({message:error.value});}
 finally{busy.value=false;}
}
async function exportLogs(summary=false){
 if(exportBusy.value)return;
 exportBusy.value=true;
 exportedPath.value='';
 try{
  exportedPath.value=await API.exportLogs(summary);
  showSnackbar({message:t('exported')});
 }catch(e){error.value=e instanceof Error?e.message:String(e);showSnackbar({message:error.value});}
 finally{exportBusy.value=false;}
}
function editName(){if(!state.value||busy.value)return;nameDraft.value=state.value.airdrop_name_custom;settingsView.value='name';}
function editDirectory(){if(!state.value||busy.value)return;directoryDraft.value=state.value.receive_directory;settingsView.value='directory';}
async function changeShareMode(mode:ShareMode){if(busy.value||!state.value||mode===state.value.share_mode)return;busy.value=true;statusEpoch++;error.value='';try{acceptStatus(await API.saveShareMode(mode));showSnackbar({message:t(state.value!.share_mode===state.value!.share_mode_active?'saved':'saved_later')});}catch(e){error.value=e instanceof Error?e.message:String(e);showSnackbar({message:error.value});}finally{busy.value=false;}}
async function changeWifi5gMode(mode:Wifi5gMode){if(busy.value||!state.value||mode===currentWifi5gMode.value)return;busy.value=true;statusEpoch++;error.value='';try{acceptStatus(await API.saveWifi5gMode(mode));showSnackbar({message:t('saved')});}catch(e){error.value=e instanceof Error?e.message:String(e);showSnackbar({message:error.value});}finally{busy.value=false;}}
async function changeFastSend(enabled:boolean){if(busy.value||!state.value)return;busy.value=true;statusEpoch++;error.value='';try{acceptStatus(await API.saveFastSend(enabled));showSnackbar({message:t('saved')});}catch(e){error.value=e instanceof Error?e.message:String(e);showSnackbar({message:error.value});}finally{busy.value=false;}}
async function changeScreenPause(enabled:boolean){if(busy.value||!state.value)return;busy.value=true;statusEpoch++;error.value='';try{acceptStatus(await API.saveScreenPause(enabled));showSnackbar({message:t('saved')});}catch(e){error.value=e instanceof Error?e.message:String(e);showSnackbar({message:error.value});}finally{busy.value=false;}}
async function saveDirectory(reset=false){if(busy.value||!state.value)return;busy.value=true;statusEpoch++;error.value='';try{acceptStatus(await API.saveDirectory(reset?'':directoryDraft.value));directoryDraft.value=state.value!.receive_directory;showSnackbar({message:t('saved')});}catch(e){error.value=e instanceof Error?e.message:String(e);showSnackbar({message:error.value});}finally{busy.value=false;}}
async function saveName(reset=false){if(busy.value||!state.value)return;busy.value=true;statusEpoch++;error.value='';try{acceptStatus(await API.saveName(reset?'':nameDraft.value));nameDraft.value=state.value!.airdrop_name_custom;showSnackbar({message:t('saved')});}catch(e){error.value=e instanceof Error?e.message:String(e);showSnackbar({message:error.value});}finally{busy.value=false;}}
function openLogs(){settingsView.value='logs';readLogs();}
onBeforeUnmount(()=>{if(timer)clearInterval(timer);document.removeEventListener('visibilitychange',poll);});
</script>
<template>
<div class="app">
 <MiuixScrollArea class="app-body">
  <MiuixTopAppBar :large="true" :title="pageTitle"><template #navigation><MiuixIconButton v-if="tab===1&&settingsView!=='main'" :aria-label="t('back')" @click="settingsView=settingsView==='licenses'?'about':'main'"><svg width="24" height="24" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8"><path d="m15 5-7 7 7 7"/></svg></MiuixIconButton></template><template #actions><MiuixIconButton v-if="settingsView!=='about'&&settingsView!=='licenses'" :aria-label="t('refresh')" :aria-busy="manualBusy" :disabled="busy||manualBusy" @click="manualRefresh"><svg :class="{'refresh-spinning':manualBusy}" width="24" height="24" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M19 9a7.5 7.5 0 1 0 .4 5M19 4v5h-5"/></svg></MiuixIconButton></template></MiuixTopAppBar>
  <div v-if="error" class="banner error" role="alert">{{error}}</div>
  <div :key="`${tab}-${settingsView}`" class="page">
   <template v-if="tab===0">
    <div v-for="issue in compatibilityIssues" :key="issue" class="banner error" style="overflow-wrap:anywhere">{{issue}}</div>
    <MiuixSmallTitle :text="t('status')"/>
    <MiuixCard>
     <MiuixBasicComponent title="AWDL"><template #end><MiuixText>{{state?serviceNames[state.awdl]||t('unknown'):t('loading')}}</MiuixText></template></MiuixBasicComponent>
     <MiuixBasicComponent :title="t('channel')"><template #end><MiuixText>{{state?channelLabel:t('loading')}}</MiuixText></template></MiuixBasicComponent>
     <MiuixBasicComponent title="QuickShare"><template #end><MiuixText>{{state?serviceNames[state.quickshare]||t('unknown'):t('loading')}}</MiuixText></template></MiuixBasicComponent>
     <MiuixBasicComponent title="OShare"><template #end><MiuixText>{{state?serviceNames[state.oshare]||t('unknown'):t('loading')}}</MiuixText></template></MiuixBasicComponent>
    </MiuixCard>
    <MiuixCard v-if="state?.follow_oshare==='on'&&oshareEnabled">
     <MiuixBasicComponent :title="t('range')" :summary="state.visibility==='everyone'?undefined:t('paused')">
      <template #end>{{visibilityNames[state.visibility??'unknown']}}</template>
     </MiuixBasicComponent>
    </MiuixCard>
    <MiuixSmallTitle :text="t('live')"/>
    <MiuixCard v-if="!recorderOn"><div class="speed-panel">
     <div v-if="!linkRate" class="empty-history">{{t(history?.counters?'loading':'empty')}}</div>
     <div v-else class="speed-values">
      <div><span class="direction">↑ {{t('send')}}</span><div class="speed-number">{{speed(linkRate.tx)}}</div><span class="speed-unit">MB/s</span></div>
      <div><span class="direction">↓ {{t('receive')}}</span><div class="speed-number">{{speed(linkRate.rx)}}</div><span class="speed-unit">MB/s</span></div>
     </div>
     <p class="name-hint">{{t('interface')}}</p>
    </div></MiuixCard>
    <template v-else>
    <MiuixCard><div class="speed-panel">
     <div class="record-heading"><b>{{t('live')}}</b><span class="record-badge" :class="{active:recording}">{{t(recording?'recording':'waiting')}}</span></div>
     <div class="speed-values"><div><span class="direction">↑ {{t('send')}}</span><div class="speed-number">{{recorderOn?speed(live?.tx_bps):'—'}}</div><span class="speed-unit">MB/s</span></div><div><span class="direction">↓ {{t('receive')}}</span><div class="speed-number">{{recorderOn?speed(live?.rx_bps):'—'}}</div><span class="speed-unit">MB/s</span></div></div>

    </div></MiuixCard>
    <div class="history-heading"><span>{{t('history')}}</span><small>{{records.length}}</small></div>
    <MiuixCard v-if="!records.length"><div class="empty-history">{{t('empty')}}</div></MiuixCard>
    <MiuixCard v-for="record in records" :key="record.id" class="history-card"><MiuixBasicComponent :title="time(record.started_at)" ><template #end><MiuixText>{{record.state==='recording'?t('recording')+' · ':''}}{{record.duration_s.toFixed(1)}} s</MiuixText></template></MiuixBasicComponent><div class="history-body"><p>↑ {{size(record.sent_bytes)}} · ↓ {{size(record.received_bytes)}}</p><p>{{t('peak')}} ↑ {{peak(record.peak_tx_bps,record.average_tx_bps)}} · ↓ {{peak(record.peak_rx_bps,record.average_rx_bps)}} MB/s</p><p>{{t('average')}} ↑ {{speed(record.average_tx_bps)}} · ↓ {{speed(record.average_rx_bps)}} MB/s</p><p v-if="record.peak_tx_bps<record.average_tx_bps||record.peak_rx_bps<record.average_rx_bps">{{t('old_peak')}}</p></div></MiuixCard>

    </template>
    <div class="about">{{t('updated')}} · {{updated||'—'}}</div>
   </template>
   <template v-else-if="settingsView==='main'">
    <MiuixSmallTitle :text="t('sharing')"/>
    <MiuixCard>
     <MiuixBasicComponent :title="t('sharing')" :summary="shareModeSummary" :disabled="busy||!state" clickable @click="settingsView='sharing'"><template #end><span class="entry-arrow">›</span></template></MiuixBasicComponent>
     <MiuixBasicComponent :title="t('wifi')" :summary="state?wifi5gModeNames[currentWifi5gMode]:t('loading')" :disabled="busy||!state" clickable @click="settingsView='wifi5g'"><template #end><span class="entry-arrow">›</span></template></MiuixBasicComponent>
    </MiuixCard>
    <MiuixSmallTitle :text="t('device')"/>
    <MiuixCard><MiuixBasicComponent :title="t('name')" :summary="oshareEnabled?(state?.airdrop_name||t('loading')):t('by_qs')" :disabled="busy||!state||!oshareEnabled" clickable @click="editName"><template #end><span class="entry-arrow">›</span></template></MiuixBasicComponent></MiuixCard>
    <MiuixSmallTitle :text="t('files')"/>
    <MiuixCard v-if="state?.follow_oshare&&oshareEnabled">
     <MiuixSwitchPreference :title="t('follow')" :model-value="state.follow_oshare==='on'" :disabled="busy" @change="changeVisibility"
      :summary="t('follow_sum')"/>
    </MiuixCard>
    <MiuixCard><MiuixBasicComponent :title="t('folder')" :summary="oshareEnabled?(state?(state.receive_directory||t('by_type')):t('loading')):t('by_qs')" :disabled="busy||!state||!oshareEnabled" clickable @click="editDirectory"><template #end><span class="entry-arrow">›</span></template></MiuixBasicComponent></MiuixCard>
    <MiuixSmallTitle :text="t('general')"/>
    <MiuixCard v-if="state?.screen_pause"><MiuixSwitchPreference :title="t('screen_title')" :summary="t('screen_sum')" :model-value="state.screen_pause==='on'" :disabled="busy" @change="changeScreenPause"/></MiuixCard>
    <MiuixCard><MiuixBasicComponent :title="t('summary')" :summary="t('summary_sum')" :disabled="exportBusy" clickable @click="exportLogs(true)"><template #end><span class="entry-arrow">↗</span></template></MiuixBasicComponent></MiuixCard>
    <MiuixCard><MiuixBasicComponent :title="t('about')" clickable @click="settingsView='about'"><template #end><span class="entry-arrow">›</span></template></MiuixBasicComponent><MiuixBasicComponent :title="t('logs')" clickable @click="openLogs"><template #end><span class="entry-arrow">›</span></template></MiuixBasicComponent><MiuixBasicComponent :title="t('export')" :summary="exportBusy?t('exporting'):undefined" :disabled="exportBusy" clickable @click="exportLogs()"><template #end><span class="entry-arrow">↗</span></template></MiuixBasicComponent></MiuixCard>
    <div v-if="exportedPath" class="export-result"><b>{{t('exported')}}</b><p>{{exportedPath}}</p></div>
   </template>
   <template v-else-if="settingsView==='sharing'">
    <MiuixSmallTitle :text="t('sharing')"/>
    <MiuixCard><MiuixRadioButtonPreference v-for="option in shareModeOptions" :key="option.value" :title="option.title" :summary="option.summary" :model-value="state?.share_mode===option.value" :disabled="busy||!state" @select="changeShareMode(option.value)"/></MiuixCard>
   </template>
   <template v-else-if="settingsView==='wifi5g'">
    <MiuixSmallTitle :text="t('wifi')"/>
    <MiuixCard><MiuixRadioButtonPreference v-for="option in wifi5gModeOptions" :key="option.value" :title="option.title" :summary="option.summary" :model-value="currentWifi5gMode===option.value" :disabled="busy||!state" @select="changeWifi5gMode(option.value)"/></MiuixCard>
    <MiuixCard v-if="state?.fast_send&&currentWifi5gMode==='coexist'"><MiuixSwitchPreference :title="t('fast_title')" :summary="t('fast_sum')" :model-value="state.fast_send==='on'" :disabled="busy" @change="changeFastSend"/></MiuixCard>
    <p class="name-hint" style="padding:12px 16px">{{t('hotspot')}}</p>
   </template>
   <template v-else-if="settingsView==='name'">
    <MiuixSmallTitle :text="t('name')"/>
    <MiuixCard><form class="name-form" @submit.prevent="saveName()">
     <MiuixInput v-model="nameDraft" :label="t('name')" :placeholder="state?.airdrop_name_default" :single-line="true" :disabled="busy"/>
     <div class="name-caption"><span>{{t('name_empty',state?.airdrop_name_default??'')}}</span><span :class="{'name-limit':nameLength>64}">{{nameLength}}/64</span></div>
     <p class="name-hint">{{t('name_hint')}}</p>
     <div class="name-actions"><MiuixButton :disabled="busy||!state||(!nameDraft&&!state.airdrop_name_custom)" @click="saveName(true)">{{t('restore')}}</MiuixButton><MiuixButton :disabled="busy||!state||nameLength>64" @click="saveName()">{{t(busy?'saving':'save')}}</MiuixButton></div>
    </form></MiuixCard>
   </template>
   <template v-else-if="settingsView==='directory'">
    <MiuixSmallTitle :text="t('files')"/>
    <MiuixCard><form class="name-form" @submit.prevent="saveDirectory()">
     <MiuixInput v-model="directoryDraft" :label="t('folder')" placeholder="Download/OPAirShare" :single-line="true" :disabled="busy"/>
     <p class="name-hint">{{t('dir_hint')}}</p>
     <p class="name-hint">{{t('dir_default')}}</p>
     <div class="name-actions"><MiuixButton :disabled="busy||!state||(!directoryDraft&&!state.receive_directory)" @click="saveDirectory(true)">{{t('restore')}}</MiuixButton><MiuixButton :disabled="busy||!state" @click="saveDirectory()">{{t(busy?'saving':'save')}}</MiuixButton></div>
    </form></MiuixCard>
   </template>
   <template v-else-if="settingsView==='about'">
    <AboutView :version="state?.version" @licenses="settingsView='licenses'"/>
   </template>
   <template v-else-if="settingsView==='licenses'">
    <LicensesView/>
   </template>
   <template v-else>
    <MiuixCard><MiuixBasicComponent :title="t('logs')"><template #end><MiuixButton :disabled="logBusy" @click="readLogs">{{t(logBusy?'loading':'refresh')}}</MiuixButton></template></MiuixBasicComponent></MiuixCard>
    <MiuixCard class="log-card"><pre>{{logs}}</pre></MiuixCard>
    <div class="log-export"><MiuixButton class="full-width" :disabled="exportBusy" @click="exportLogs()">{{t(exportBusy?'exporting':'export')}}</MiuixButton></div>
    <div v-if="exportedPath" class="export-result"><b>{{t('exported')}}</b><p>{{exportedPath}}</p></div>
   </template>
  </div>
 </MiuixScrollArea>
 <div v-if="settingsView!=='about'&&settingsView!=='licenses'" class="bottom"><MiuixNavigationBar v-model="tab" :items="navItems"><template #icon="{index}"><MiuixIcon :icon="icons[index]" :size="26"/></template></MiuixNavigationBar></div>
</div>
<MiuixSnackbarHost/>
</template>
