import http from 'k6/http';
import { check } from 'k6';
import { Counter } from 'k6/metrics';

const accepted = new Counter('transactions_accepted');
const rejected = new Counter('transactions_rejected');
const BASE_URL = __ENV.BASE_URL || 'http://localhost:8080';

export const options = {
  scenarios: {
    ingestion: {
      executor: 'constant-vus',
      vus: Number(__ENV.VUS || 10),
      duration: __ENV.DURATION || '60s',
    },
  },
  thresholds: {
    http_req_failed: ['rate<0.01'],
    http_req_duration: ['p(95)<500', 'p(99)<1500'],
  },
};

export default function () {
  const accountId = `LOAD-${__VU}`;
  const sequenceNumber = __ITER + 1;
  const unique = `${__VU}-${__ITER}-${Date.now()}`;
  const payload = {
    transactionId: `TX-${unique}`,
    requestId: `REQ-${unique}`,
    accountId,
    transactionType: 'CREDIT',
    amount: '1.00',
    currency: 'INR',
    sequenceNumber,
    simulateTransientFailure: false,
  };

  const response = http.post(`${BASE_URL}/api/v1/transactions`, JSON.stringify(payload), {
    headers: { 'Content-Type': 'application/json' },
  });
  const ok = check(response, {
    'ingestion accepted (202)': (r) => r.status === 202,
  });
  if (ok) accepted.add(1); else rejected.add(1);
}
