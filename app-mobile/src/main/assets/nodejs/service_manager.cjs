// Service manager: the single long-lived Node program started by NodeRuntime.
// One control HTTP server on 127.0.0.1; every spider package runs in its own
// Worker Thread, with diagnostics collected by the manager.
const http = require('http');
const fs = require('fs');
const path = require('path');
const { Worker } = require('worker_threads');

const services = new Map();
const operations = new Map();
function serializeService(id, action) {
  const previous = operations.get(id) || Promise.resolve();
  const next = previous.catch(() => {}).then(action);
  operations.set(id, next);
  const cleanup = () => { if (operations.get(id) === next) operations.delete(id); };
  next.then(cleanup, cleanup);
  return next;
}
let controlPort = 0;
const managerDir = __dirname;
const workerEntryPath = path.join(managerDir, 'worker_entry.cjs');
const managerLogPath = path.join(managerDir, 'manager.log');

// stdout is not visible on Android; keep a small tail for the host diagnostics.
let managerLogBytes = 0;
try {
  if (fs.existsSync(managerLogPath)) managerLogBytes = fs.statSync(managerLogPath).size;
} catch (_) {}
function appendManagerLog(level, args) {
  if (managerLogBytes > 192 * 1024) return;
  try {
    const text = args
      .map((value) => {
        if (value == null) return '';
        if (typeof value === 'string') return value;
        try { return JSON.stringify(value); } catch (_) { return String(value); }
      })
      .join(' ')
      .slice(0, 2000);
    const line = `${new Date().toISOString()} [${level}] ${text}\n`;
    fs.appendFileSync(managerLogPath, line, 'utf8');
    managerLogBytes += Buffer.byteLength(line);
  } catch (_) {}
}
['log', 'warn', 'error'].forEach((level) => {
  const original = console[level];
  console[level] = function patchedConsole(...args) {
    try { original.apply(console, args); } catch (_) {}
    appendManagerLog(level, args);
  };
});

function sendJson(res, status, payload) {
  res.writeHead(status, { 'Content-Type': 'application/json; charset=utf-8' });
  res.end(JSON.stringify(payload));
}

function readBody(req) {
  return new Promise((resolve, reject) => {
    const chunks = [];
    req.on('data', (chunk) => chunks.push(chunk));
    req.on('end', () => {
      try {
        resolve(JSON.parse(Buffer.concat(chunks).toString('utf8') || '{}'));
      } catch (error) {
        reject(error);
      }
    });
    req.on('error', reject);
  });
}

function serviceStatus(id) {
  const service = services.get(id);
  if (!service) return null;
  return {
    id,
    port: service.port || 0,
    status: service.status,
    workingDir: service.workingDir,
    startedAt: service.startedAt || 0,
    lastError: service.lastError || '',
  };
}

function startWorker(id, scriptPath, workingDir, env) {
  return new Promise((resolve, reject) => {
    const service = {
      worker: null,
      port: 0,
      status: 'starting',
      workingDir,
      scriptPath,
      startedAt: Date.now(),
      lastError: '',
    };
    services.set(id, service);
    let settled = false;
    const timeout = setTimeout(() => {
      if (settled) return;
      settled = true;
      // 首启引导壳要在 Worker 内现下载数 MB 本体才监听：10 秒没报端口
      // 只先回宿主继续探测，Worker 不杀、状态保持 starting，端口到了
      // 下面的 message 处理照常置 running。
      resolve(service.port || 0);
    }, 10000);

    let worker;
    try {
      worker = new Worker(workerEntryPath, {
        workerData: { id, scriptPath, workingDir, env: env || {} },
      });
    } catch (error) {
      clearTimeout(timeout);
      service.status = 'error';
      service.lastError = error.message;
      reject(error);
      return;
    }
    service.worker = worker;

    worker.on('message', (message) => {
      if (!message || typeof message !== 'object') return;
      if (message.type === 'port' && typeof message.port === 'number') {
        service.port = message.port;
        service.status = 'running';
        service.lastError = '';
        console.log(`[ServiceManager] service ${id} listening on ${message.port}`);
        if (!settled) {
          settled = true;
          clearTimeout(timeout);
          resolve(message.port);
        }
      } else if (message.type === 'error') {
        service.lastError = String(message.message || 'worker error');
        console.error(`[Worker:${id}] ${service.lastError}`);
      } else if (message.type === 'log') {
        console.log(`[Worker:${id}] ${message.message}`);
      }
    });

    worker.on('error', (error) => {
      console.error(`[ServiceManager] worker ${id} error:`, error.message);
      service.status = 'error';
      service.lastError = error.message;
      if (!settled) {
        settled = true;
        clearTimeout(timeout);
        reject(error);
      }
    });

    worker.on('exit', (code) => {
      console.log(`[ServiceManager] worker ${id} exited with code ${code}`);
      const wasRunning = service.status === 'running';
      service.status = code === 0 || service.stopping ? 'stopped' : 'error';
      if (code !== 0 && !service.stopping) service.lastError = `worker exited with code ${code}`;
      if (!settled) {
        settled = true;
        clearTimeout(timeout);
        reject(new Error(service.lastError || `worker ${id} exited with code ${code}`));
      }
      service.port = 0;
    });
  });
}

function terminateWorker(id) {
  return new Promise((resolve) => {
    const service = services.get(id);
    if (!service || !service.worker) {
      services.delete(id);
      resolve();
      return;
    }
    const worker = service.worker;
    service.stopping = true;
    service.status = 'shutdown';
    const timeout = setTimeout(() => {
      console.log(`[ServiceManager] terminating worker ${id}`);
      worker.terminate().then(resolve, resolve);
      service.worker = null;
      service.port = 0;
    }, 3500);
    try {
      worker.postMessage({ type: 'shutdown' });
    } catch (_) {}
    worker.once('exit', () => {
      clearTimeout(timeout);
      service.worker = null;
      service.port = 0;
      resolve();
    });
  });
}

async function handleStart(req, res) {
  let body;
  try {
    body = await readBody(req);
  } catch (_) {
    return sendJson(res, 400, { success: false, error: 'Invalid JSON body' });
  }
  const { id, scriptPath, workingDir, env } = body || {};
  if (!id || !scriptPath || !workingDir) {
    return sendJson(res, 400, { success: false, error: 'Missing id/scriptPath/workingDir' });
  }
  return serializeService(id, async () => {
  if (services.has(id)) {
    try {
      await terminateWorker(id);
    } catch (error) {
      console.error(`[ServiceManager] stop old worker failed:`, error.message);
    }
  }
  console.log(`[ServiceManager] start ${id} script=${scriptPath} dir=${workingDir}`);
  try {
    const port = await startWorker(id, scriptPath, workingDir, env || {});
    sendJson(res, 200, { success: true, id, port, status: services.get(id)?.status || 'unknown' });
  } catch (error) {
    console.error(`[ServiceManager] start ${id} failed:`, error.message);
    sendJson(res, 500, { success: false, error: error.message });
  }
  });
}

async function handleStop(req, res) {
  let body;
  try {
    body = await readBody(req);
  } catch (_) {
    return sendJson(res, 400, { success: false, error: 'Invalid JSON body' });
  }
  const { id } = body || {};
  if (!id) return sendJson(res, 400, { success: false, error: 'Missing id' });
  return serializeService(id, async () => {
  if (!services.has(id)) return sendJson(res, 200, { success: true, id, status: 'not-running' });
  try {
    await terminateWorker(id);
    services.delete(id);
    sendJson(res, 200, { success: true, id });
  } catch (error) {
    sendJson(res, 500, { success: false, error: error.message });
  }
  });
}

function handleList(req, res) {
  const list = [];
  for (const id of services.keys()) list.push(serviceStatus(id));
  sendJson(res, 200, { success: true, services: list });
}

function handleStatus(req, res, query) {
  const id = query.get('id') || '';
  const service = serviceStatus(id);
  if (!service) return sendJson(res, 404, { success: false, error: `service ${id} not found` });
  sendJson(res, 200, { success: true, service });
}

function handleLogs(req, res, query) {
  const id = query.get('id') || '';
  const service = services.get(id);
  const dir = service ? service.workingDir : query.get('dir') || '';
  if (!dir) return sendJson(res, 400, { success: false, error: 'Missing service dir' });
  try {
    const file = path.join(dir, 'service.log');
    const text = fs.existsSync(file) ? fs.readFileSync(file, 'utf8') : '';
    const lines = text.trim().split('\n').filter(Boolean);
    sendJson(res, 200, { success: true, lines: lines.slice(-200) });
  } catch (error) {
    sendJson(res, 500, { success: false, error: error.message });
  }
}

function handleHealth(req, res) {
  sendJson(res, 200, {
    success: true,
    uptime: process.uptime(),
    nodeVersion: process.version,
    pid: process.pid,
    serviceCount: services.size,
  });
}

const controlServer = http.createServer(async (req, res) => {
  const parsed = new URL(req.url || '/', 'http://127.0.0.1');
  const method = req.method || 'GET';
  try {
    if (method === 'POST' && parsed.pathname === '/start') return await handleStart(req, res);
    if (method === 'POST' && parsed.pathname === '/stop') return await handleStop(req, res);
    if (method === 'GET' && parsed.pathname === '/list') return handleList(req, res);
    if (method === 'GET' && parsed.pathname === '/status') return handleStatus(req, res, parsed.searchParams);
    if (method === 'GET' && parsed.pathname === '/logs') return handleLogs(req, res, parsed.searchParams);
    if (method === 'GET' && parsed.pathname === '/health') return handleHealth(req, res);
    sendJson(res, 404, { error: 'Not Found' });
  } catch (error) {
    console.error('[ServiceManager] request failed:', error);
    sendJson(res, 500, { error: error.message });
  }
});

controlServer.listen(0, '127.0.0.1', () => {
  controlPort = controlServer.address().port;
  const portFile = path.join(managerDir, 'service_manager_port.txt');
  try {
    fs.writeFileSync(portFile, String(controlPort), 'utf8');
  } catch (error) {
    console.error('[ServiceManager] port file failed:', error.message);
  }
  console.log(`[ServiceManager] control port ${controlPort}`);
});

async function shutdown(reason) {
  console.log(`[ServiceManager] shutting down (${reason})`);
  for (const id of Array.from(services.keys())) {
    try {
      await terminateWorker(id);
    } catch (_) {}
  }
  controlServer.close();
  try {
    fs.unlinkSync(path.join(managerDir, 'service_manager_port.txt'));
  } catch (_) {}
}

process.on('SIGTERM', () => shutdown('SIGTERM'));
process.on('SIGINT', () => shutdown('SIGINT'));
process.on('uncaughtException', (error) => {
  console.error('[ServiceManager] uncaught:', error.message, error.stack);
});
process.on('unhandledRejection', (reason) => {
  console.error('[ServiceManager] unhandled rejection:', reason);
});
console.log(`[ServiceManager] node ${process.version} pid ${process.pid}`);
