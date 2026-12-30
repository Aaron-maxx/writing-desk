import Fastify from 'fastify';
import fastifyStatic from '@fastify/static';
import fastifyMultipart from '@fastify/multipart';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { registerApi } from './api.js';
import { APP_VERSION } from './util.js';

const __dirname = path.dirname(fileURLToPath(import.meta.url));

export async function buildApp({
  db,
  webDir = process.env.WRITE_WEB_DIR || path.resolve(__dirname, '../../apps/web/dist'),
  backupDir = process.env.WRITE_BACKUP_DIR || '/root/backups/写作台',
  dataDir = process.env.WRITE_DATA_DIR || path.resolve(__dirname, '../data'),
  logger = false,
} = {}) {
  const app = Fastify({ logger, bodyLimit: 6 * 1024 * 1024, trustProxy: false });

  // P2-03 桌面客户端（Tauri）以独立源访问本机/自建服务：只放行桌面客户端源与显式配置的来源
  const desktopOrigins = new Set([
    'tauri://localhost', 'http://tauri.localhost', 'https://tauri.localhost',
    ...String(process.env.WRITE_CORS_ORIGINS || '').split(',').map((s) => s.trim()).filter(Boolean),
  ]);
  app.addHook('onRequest', async (req, reply) => {
    const origin = req.headers.origin;
    if (origin && desktopOrigins.has(origin)) {
      reply.header('Access-Control-Allow-Origin', origin);
      reply.header('Vary', 'Origin');
      reply.header('Access-Control-Allow-Credentials', 'true');
      reply.header('Access-Control-Allow-Methods', 'GET,POST,PUT,PATCH,DELETE,OPTIONS');
      reply.header('Access-Control-Allow-Headers', 'Content-Type, Authorization');
      reply.header('Access-Control-Max-Age', '600');
      if (req.method === 'OPTIONS') return reply.code(204).send();
    }
  });

  app.addHook('onRequest', async (req, reply) => {
    reply.header('X-Content-Type-Options', 'nosniff');
    reply.header('Referrer-Policy', 'same-origin');
    reply.header('X-Frame-Options', 'DENY');
  });
  app.addHook('onResponse', async (req, reply) => {
    if (!process.env.WRITE_TEST_SILENT) {
      const url = String(req.url || '').split('?')[0];
      const ms = typeof reply.elapsedTime === 'number' ? reply.elapsedTime.toFixed(1) : '-';
      console.log(`${new Date().toISOString()} ${req.method} ${url} ${reply.statusCode} ${ms}ms`);
    }
  });

  await app.register(fastifyMultipart, {
    limits: { fileSize: 100 * 1024 * 1024, files: 1, fields: 20 },
  });

  // API 同时挂在 /write/api 与 /api（后者只供本机运维/测试直连使用；nginx 只对外暴露 /write/）
  await app.register(async (instance) => registerApi(instance, { db, backupDir, dataDir }), { prefix: '/write/api' });
  await app.register(async (instance) => registerApi(instance, { db, backupDir, dataDir }), { prefix: '/api' });

  app.get('/', async (req, reply) => reply.redirect('/write/'));

  if (fs.existsSync(path.join(webDir, 'index.html'))) {
    await app.register(fastifyStatic, {
      root: webDir,
      prefix: '/write/',
      decorateReply: true,
      index: ['index.html'],
      setHeaders(reply, filePath) {
        if (filePath.endsWith('index.html') || filePath.endsWith('sw.js') || filePath.endsWith('manifest.webmanifest') || filePath.endsWith('registerSW.js')) {
          reply.header('Cache-Control', 'no-cache, must-revalidate');
        } else if (filePath.includes(`${path.sep}assets${path.sep}`)) {
          reply.header('Cache-Control', 'public, max-age=31536000, immutable');
        } else {
          reply.header('Cache-Control', 'public, max-age=3600');
        }
      },
    });
  } else {
    app.get('/write/', async (req, reply) => reply.code(503).type('text/plain; charset=utf-8').send('Web 前端尚未构建（apps/web/dist 不存在）'));
  }

  app.setNotFoundHandler((req, reply) => {
    const url = String(req.url || '');
    if ((req.method === 'GET' || req.method === 'HEAD') && (url === '/write/' || (url.startsWith('/write/') && !url.startsWith('/write/api/')))) {
      if (!url.includes('.')) {
        return reply.code(200).type('text/html; charset=utf-8').header('Cache-Control', 'no-cache, must-revalidate').sendFile('index.html');
      }
    }
    return reply.code(404).send({ ok: false, error: { code: 'not-found', message: '资源不存在' } });
  });

  app.get('/write', async (req, reply) => reply.redirect('/write/'));

  app.decorate('appVersion', APP_VERSION);
  return app;
}
