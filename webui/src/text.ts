import {translations} from './translations';

export type TextKey=keyof typeof translations.en;

/** Same rules as Text.java in the bridge: first preferred language with a translation, else English. */
export function languageTag(preferred:readonly string[]):string {
 for(const value of preferred){
  const [language='',...rest]=value.split(/[-_]/),lower=language.toLowerCase();
  const has=(part:string)=>rest.some(item=>item.toLowerCase()===part);
  if(lower==='zh')return has('hant')||(!has('hans')&&(has('tw')||has('hk')||has('mo')))?'zh-TW':'zh-CN';
  if(lower==='pt')return has('br')?'pt-BR':'pt';
  // ColorOS languages without a translation of their own.
  if(lower==='ug'||lower==='bo')return 'zh-CN';
  if(lower==='kea')return 'pt';
  const tag=lower==='in'?'id':lower==='tl'?'fil':lower;
  if(Object.keys(translations).includes(tag))return tag;
 }
 return 'en';
}
export const locale=languageTag(navigator.languages?.length?navigator.languages:[navigator.language]);
export const chinese=locale.startsWith('zh');
const table:Partial<Record<TextKey,string>>=translations[locale as keyof typeof translations];

export function t(key:TextKey,...values:string[]):string {
 return (table[key]??translations.en[key]).replace(/\{(\d)\}/g,(_,index)=>values[Number(index)]??'');
}
