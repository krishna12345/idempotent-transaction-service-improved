import http from 'k6/http';
import { check } from 'k6';

const BASE_URL = __ENV.BASE_URL || 'http://localhost:8080';
export const options = {
  scenarios: { processing: { executor: 'constant-vus', vus: Number(__ENV.VUS || 5), duration: __ENV.DURATION || '30s' } },
  thresholds: { http_req_failed: ['rate<0.01'], http_req_duration: ['p(95)<2000'] },
};

export default function () {
  const response = http.post(`${BASE_URL}/api/v1/processing/run`, null);
  check(response, { 'processing trigger succeeds': (r) => r.status === 200 });
}
