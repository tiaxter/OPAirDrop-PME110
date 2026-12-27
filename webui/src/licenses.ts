import {chinese} from './text';
// Project descriptions exist in Chinese and English only.
const pick=(zh:string,en:string)=>chinese?zh:en;
export interface LicenseProject {
 name:string;url:string;usage:string;license:string;note?:string;licenseUrl?:string;
}
export const licenseGroups:{title:string;projects:LicenseProject[]}[]=[
 {title:pick('参考项目',"Reference projects"),projects:[
  {name:'OnePlusOSS',url:'https://github.com/OnePlusOSS/kernel_manifest',usage:pick('内核、Qualcomm WLAN 与 Oplus Wonder 源码基线',"Source baseline for the kernel, Qualcomm WLAN and Oplus Wonder"),license:'GPL-2.0-only · ISC',note:pick('按源码文件分别授权：内核与 Wonder 使用 GPLv2，相关 Qualcomm WLAN 文件使用 ISC；清单仓库本身未声明统一许可证。',"Licensed per source file: GPLv2 for the kernel and Wonder, ISC for the Qualcomm WLAN files. The manifest repository itself declares no single license."),licenseUrl:'https://github.com/Weverses/OPAirDrop/blob/main/THIRD_PARTY_NOTICES.md'},
  {name:'34306 / AirDropVivoCN',url:'https://github.com/34306/AirDropVivoCN',usage:pick('早期研究与部署方案',"Early research and deployment approach"),license:'GPL-3.0',licenseUrl:'https://github.com/34306/AirDropVivoCN/blob/main/LICENSE'},
  {name:'thelok1s / mosey-extended',url:'https://github.com/thelok1s/mosey-extended',usage:pick('KernelSU 模块组织、Mosey 部署与服务接入',"KernelSU module layout, Mosey deployment and service integration"),license:'GPL-2.0',licenseUrl:'https://github.com/thelok1s/mosey-extended/blob/main/LICENSE'},
  {name:'FeelLiao / mosey-bada',url:'https://github.com/FeelLiao/mosey-bada',usage:pick('原生 Binder 服务接入与用户态分享架构',"Native Binder service integration and user-space sharing architecture"),license:pick('未声明许可证',"No license declared"),note:pick('上游仓库未提供统一许可证。个别文件的许可声明仅适用于对应文件。',"The upstream repository has no single license. Notices in individual files apply to those files only.")},
  {name:'seemoo-lab / owl',url:'https://github.com/seemoo-lab/owl',usage:pick('AWDL 帧格式与频道字段分析',"Analysis of AWDL frame format and channel fields"),license:'GPL-3.0',licenseUrl:'https://github.com/seemoo-lab/owl#license'},
  {name:'t4t5 / owly',url:'https://github.com/t4t5/owly',usage:pick('原 omdrop-owl；AWDL 时间窗口、固定频道与吞吐优化',"Formerly omdrop-owl; AWDL time windows, fixed channel and throughput tuning"),license:'MIT',licenseUrl:'https://github.com/t4t5/owly/blob/main/LICENSE'},
  {name:'UvejsGj / Windfall',url:'https://github.com/UvejsGj/Windfall',usage:pick('无线重传、接收响应与传输性能分析',"Analysis of radio retransmission, receive response and transfer performance"),license:'MIT',licenseUrl:'https://github.com/UvejsGj/Windfall/blob/main/LICENSE'},
  {name:'luyanci / hybrid-miuix-webui',url:'https://github.com/luyanci/hybrid-miuix-webui',usage:pick('WebUI 组件布局与界面组织',"WebUI component layout and interface structure"),license:'Apache-2.0',licenseUrl:'https://github.com/luyanci/hybrid-miuix-webui/blob/main/LICENSE'},
  {name:'Unlock CN GMS v3.8',url:'https://github.com/Weverses/OPAirDrop/tree/main/third-party/unlock-cn-gms',usage:pick('fei-ke · 内置国行 GMS 解锁',"fei-ke \u00b7 bundled GMS unlock for Chinese ROMs"),license:pick('未声明许可证',"No license declared"),note:pick('集成所用的原始压缩包没有附带许可证；保留原作者信息与来源记录。',"The original archive came without a license. The author and source records are kept.")},
 ]},
 {title:pick('组件与运行环境',"Components and runtime"),projects:[
  {name:'Vue',url:'https://github.com/vuejs/core',usage:pick('WebUI 应用框架 · 3.5.38',"WebUI application framework \u00b7 3.5.38"),license:'MIT',licenseUrl:'https://github.com/vuejs/core/blob/main/LICENSE'},
  {name:'miuix-vue',url:'https://github.com/YuKongA/miuix-vue',usage:pick('WebUI 组件 · 0.1.1',"WebUI components \u00b7 0.1.1"),license:'Apache-2.0',licenseUrl:'https://github.com/YuKongA/miuix-vue/blob/main/LICENSE'},
  {name:'Motion for Vue',url:'https://github.com/motiondivision/motion-vue',usage:pick('界面动画 · motion-v 2.8.0',"Interface animation \u00b7 motion-v 2.8.0"),license:'MIT',licenseUrl:'https://github.com/motiondivision/motion-vue/blob/main/LICENSE'},
  {name:'Motion',url:'https://github.com/motiondivision/motion',usage:pick('动画运行依赖 · motion-dom / motion-utils',"Animation runtime \u00b7 motion-dom / motion-utils"),license:'MIT',licenseUrl:'https://github.com/motiondivision/motion/blob/main/LICENSE.md'},
  {name:'Vite',url:'https://github.com/vitejs/vite',usage:pick('WebUI 构建工具',"WebUI build tool"),license:'MIT',licenseUrl:'https://github.com/vitejs/vite/blob/main/LICENSE'},
  {name:'Gradle',url:'https://github.com/gradle/gradle',usage:pick('Android 桥接构建工具',"Android bridge build tool"),license:'Apache-2.0',licenseUrl:'https://github.com/gradle/gradle/blob/master/LICENSE'},
  {name:'DexKit',url:'https://github.com/LuckyPray/DexKit',usage:pick('OShare 内部入口语义解析 · 2.3.0',"Resolves OShare internal entry points \u00b7 2.3.0"),license:'LGPL-3.0 · Apache-2.0',note:pick('2.3.0 的 Maven POM 列出 LGPLv3 与 Apache 2.0，具体组件沿用其原始许可声明。',"The Maven POM of 2.3.0 lists LGPLv3 and Apache 2.0. Each component keeps its original license notice."),licenseUrl:'https://repo.maven.apache.org/maven2/org/luckypray/dexkit/2.3.0/dexkit-2.3.0.pom'},
  {name:'libxposed API',url:'https://github.com/libxposed/api',usage:pick('OShare / Mosey 桥接接口',"OShare / Mosey bridge interface"),license:'Apache-2.0',licenseUrl:'https://github.com/libxposed/api#license'},
  {name:'LSPosed',url:'https://github.com/LSPosed/LSPosed',usage:pick('Android 桥接运行环境',"Android bridge runtime"),license:'GPL-3.0',licenseUrl:'https://github.com/LSPosed/LSPosed/blob/master/LICENSE'},
  {name:'KernelSU',url:'https://github.com/tiann/KernelSU',usage:pick('模块、挂载与 WebUI 运行环境',"Runtime for the module, mounts and WebUI"),license:'GPL-2.0-only · GPL-3.0-or-later',note:pick('kernel 目录使用 GPL-2.0-only，其余部分使用 GPL-3.0-or-later。',"The kernel directory is GPL-2.0-only, the rest is GPL-3.0-or-later."),licenseUrl:'https://github.com/tiann/KernelSU#license'},
  {name:pick('Kotlin 标准库',"Kotlin standard library"),url:'https://github.com/JetBrains/kotlin',usage:pick('Android 桥接运行依赖 · 2.2.21',"Android bridge runtime dependency \u00b7 2.2.21"),license:'Apache-2.0',licenseUrl:'https://github.com/JetBrains/kotlin/blob/master/license/LICENSE.txt'},
  {name:'FlatBuffers Java',url:'https://github.com/google/flatbuffers',usage:pick('DexKit 传递依赖 · 23.5.26',"Transitive dependency of DexKit \u00b7 23.5.26"),license:'Apache-2.0',licenseUrl:'https://github.com/google/flatbuffers/blob/master/LICENSE'},
 ]},
];
