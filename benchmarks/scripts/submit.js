import http from 'k6/http';
import { check } from 'k6';
import { Trend } from 'k6/metrics';

const root = __ENV.NEXUS_URL || 'http://localhost:8080';
const completion = new Trend('observed_completion_ms', true);

export const options = {
  scenarios: {
    submit: {
      executor: 'shared-iterations',
      vus: Number(__ENV.NEXUS_VUS || 2),
      iterations: Number(__ENV.NEXUS_ITERATIONS || 20),
      maxDuration: '2m',
    },
  },
};

export function setup() {
  if (!__ENV.NEXUS_EMAIL || !__ENV.NEXUS_PASSWORD) throw new Error('Configure NEXUS_EMAIL and NEXUS_PASSWORD');
  const response = http.post(root + '/api/v1/auth/login',
    JSON.stringify({ email: __ENV.NEXUS_EMAIL, password: __ENV.NEXUS_PASSWORD }),
    { headers: { 'Content-Type': 'application/json' } });
  if (response.status !== 200) throw new Error('Login failed: ' + response.status);
  return { token: response.json('accessToken') };
}

export default function ({ token }) {
  const headers = { Authorization: 'Bearer ' + token, 'Content-Type': 'application/json' };
  const priority = ['HIGH', 'NORMAL', 'LOW'][(__VU + __ITER) % 3];
  const start = Date.now();
  const response = http.post(root + '/api/v1/tasks',
    JSON.stringify({ name: 'Benchmark checksum', type: 'CHECKSUM', payload: { content: 'nexusqueue' },
      priority, maxAttempts: 2, timeoutSeconds: 15 }),
    { headers, tags: { operation: 'submit' } });
  if (!check(response, { 'accepted task': (result) => result.status === 202 })) return;
  const task = http.get(root + response.json('statusUrl'), { headers, tags: { operation: 'inspect' } });
  if (task.status === 200 && task.json('status') === 'COMPLETED') completion.add(Date.now() - start);
}

export function handleSummary(data) {
  return { stdout: JSON.stringify(data, null, 2) + '\n' };
}
