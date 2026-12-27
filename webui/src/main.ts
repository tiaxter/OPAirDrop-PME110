import {createApp} from 'vue';
import 'miuix-vue/style.css';
import './style.css';
import {locale} from './text';
import App from './App.vue';
document.documentElement.lang=locale;
document.documentElement.dir=locale==='ar'?'rtl':'ltr';
createApp(App).mount('#app');
