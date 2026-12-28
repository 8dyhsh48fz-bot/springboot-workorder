import http from 'k6/http';
import { check, sleep } from 'k6';

export const options = {
  stages: [
    { duration: '10s', target: 20 },
    { duration: '20s', target: 50 },
    { duration: '5s', target: 0 },
  ],
  thresholds: {
    http_req_failed: ['rate<0.01'],
    http_req_duration: ['p(95)<200'],
  },
};

const BASE_URL = __ENV.BASE_URL || 'http://localhost:8080';

export function setup() {
  const res = http.post(
    `${BASE_URL}/users/login`,
    JSON.stringify({ username: 'approver', password: '123456' }),
    { headers: { 'Content-Type': 'application/json' } }
  );
  check(res, { 'login ok': (r) => r.status === 200 });
  return { token: res.json('data.token') };
}

export default function (data) {
  const params = { headers: { Authorization: `Bearer ${data.token}` } };
  const detailRes = http.get(`${BASE_URL}/work-orders/1`, params);
  check(detailRes, { 'detail 200': (r) => r.status === 200 });

  const listRes = http.get(`${BASE_URL}/work-orders?page=1&size=10`, params);
  check(listRes, { 'list 200': (r) => r.status === 200 });
  sleep(0.1);
}
