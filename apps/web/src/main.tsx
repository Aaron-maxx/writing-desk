import { StrictMode } from 'react';
import { createRoot } from 'react-dom/client';
import { registerSW } from 'virtual:pwa-register';
import App from './App';
import './styles.css';

let updateSW: ((reloadPage?: boolean) => Promise<void>) | null = null;

function showUpdateBanner() {
  if (document.getElementById('pwa-update-banner')) return;
  const banner = document.createElement('div');
  banner.id = 'pwa-update-banner';
  banner.setAttribute('role', 'status');
  banner.style.cssText = [
    'position:fixed', 'left:50%', 'bottom:24px', 'transform:translateX(-50%)', 'z-index:120',
    'background:#24221d', 'color:#fffdf8', 'padding:10px 14px', 'border-radius:12px',
    'display:flex', 'gap:10px', 'align-items:center', 'font-size:12px',
    'box-shadow:0 10px 28px rgba(0,0,0,.3)', 'max-width:92vw',
  ].join(';');
  const text = document.createElement('span');
  text.textContent = '写作台有新版本可用';
  const btn = document.createElement('button');
  btn.textContent = '点击更新';
  btn.style.cssText = 'border:0;background:#f6efdf;color:#214a3e;border-radius:8px;padding:5px 10px;font-weight:700;cursor:pointer';
  btn.onclick = () => { void updateSW?.(true); };
  const close = document.createElement('button');
  close.textContent = '稍后';
  close.style.cssText = 'border:0;background:transparent;color:#d8d2c2;cursor:pointer';
  close.onclick = () => banner.remove();
  banner.append(text, btn, close);
  document.body.appendChild(banner);
}

updateSW = registerSW({
  immediate: true,
  onNeedRefresh() {
    showUpdateBanner();
  },
  onOfflineReady() {
    // 离线可用时给一个非侵入提示
    try { console.info('[写作台] 离线缓存已就绪'); } catch { /* ignore */ }
  },
});

const container = document.getElementById('root');
if (container) {
  createRoot(container).render(
    <StrictMode>
      <App />
    </StrictMode>,
  );
}
