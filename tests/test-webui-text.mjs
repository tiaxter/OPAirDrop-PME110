import ts from '../webui/node_modules/typescript/lib/typescript.js';
import {readFileSync} from 'node:fs';
import vm from 'node:vm';
import assert from 'node:assert/strict';

// Load the real tables and language rules as they run in the page.
const read=name=>readFileSync(new URL(`../webui/src/${name}`,import.meta.url),'utf8');
function load(languages){
 const context={navigator:{languages,language:languages[0]}};
 const source=(read('translations.ts')+read('text.ts').replace(/^import .*\n/m,'')).replace(/^export /gm,'')+'\nglobalThis.text={translations,languageTag,locale,t};';
 vm.runInNewContext(ts.transpileModule(source,{compilerOptions:{target:ts.ScriptTarget.ES2020,module:ts.ModuleKind.None}}).outputText,context);
 return context.text;
}
const {translations,languageTag}=load(['en']);
const keys=Object.keys(translations.en),marks=value=>(value.match(/\{\d\}/g)??[]).sort().join();
assert.equal(Object.keys(translations).length,26);
for(const [tag,table] of Object.entries(translations)){
 assert.deepEqual(Object.keys(table),keys,tag);
 for(const key of keys){assert.ok(table[key].trim(),`${tag}.${key}`);assert.equal(marks(table[key]),marks(translations.en[key]),`${tag}.${key}`);}
}
// The bridge and the WebUI must offer the same languages.
const bridge=readFileSync(new URL('../oshare/app/src/main/java/com/tlsu/oshareairdrop/Translations.java',import.meta.url),'utf8');
assert.deepEqual([...bridge.matchAll(/case "([^"]+)"/g)].map(match=>match[1]).sort(),Object.keys(translations).sort());
for(const [input,expected] of [[['it-IT'],'it'],[['zh-Hant-HK'],'zh-TW'],[['zh-TW'],'zh-TW'],[['zh-Hans-TW'],'zh-CN'],[['zh'],'zh-CN'],[['pt-BR'],'pt-BR'],[['pt-PT'],'pt'],
 [['in-ID'],'id'],[['tl'],'fil'],[['bo-CN'],'zh-CN'],[['kea'],'pt'],[['sv-SE','de-DE'],'de'],[['sv-SE'],'en'],[['constructor'],'en'],[[],'en']])assert.equal(languageTag(input),expected,input.join());
const italian=load(['it-IT']);
assert.equal(italian.t('settings'),'Impostazioni');assert.match(italian.t('pending','OShare','Quick Share'),/^OShare .*Quick Share\)$/);
const used=['App.vue','api.ts','components/AboutView.vue','components/LicensesView.vue'].map(read).join('\n');
assert.doesNotMatch(used,/[\u4e00-\u9fff]/);
for(const key of keys)assert.ok(new RegExp(`['"]${key}['"]`).test(used),`unused ${key}`);
console.log('WebUI text passed: 26 complete languages, placeholders, bridge parity, language rules and no fixed Chinese text.');
