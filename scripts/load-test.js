import http from 'k6/http';
import { check } from 'k6';

export const options = { vus: 50, duration: '10s' };

export default function () {
  const token = __ENV.TOKEN;
  const res = http.post(__ENV.BASE + '/api/seckill/submit',
    JSON.stringify({ itemId: 1, quantity: 1 }),
    { headers: { 'Content-Type': 'application/json', Authorization: 'Bearer ' + token } });
  check(res, { 'status 200': r => r.status === 200 });
}
