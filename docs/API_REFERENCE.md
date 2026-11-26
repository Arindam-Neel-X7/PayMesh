\# PayMesh REST API Reference



\## 1. Base URL



`http://127.0.0.1:8081`



All examples refer to an isolated local PayMesh environment containing simulated accounts.



Payment APIs are disabled by default and require the explicit configuration property `paymesh.demo.payment-api-enabled=true`.



\## 2. Endpoint Inventory



| Method | Endpoint | Description |

|---|---|---|

| GET | /actuator/health | Application health |

| GET | /api/accounts | List accounts |

| POST | /api/accounts | Create an account |

| POST | /api/payments | Submit a payment |

| GET | /api/payments/{transactionId} | Retrieve payment details |

| GET | /api/payments/{transactionId}/ledger | Retrieve payment ledger |

| GET | /api/accounts/{accountId}/payments | Retrieve account payment history |

| GET | /api/accounts/{accountId}/ledger | Retrieve account ledger |



\## 3. Application Health



`GET /actuator/health`



A healthy application reports a JSON response containing `"status": "UP"`.



\## 4. Payment Submission



`POST /api/payments`



Content-Type: application/json



\### Request Fields



| Field | Type | Description |

|---|---|---|

| clientPaymentId | UUID | Client-generated idempotency identifier |

| senderAccountId | UUID | Sender account |

| receiverAccountId | UUID | Receiver account |

| amount | Decimal | Positive monetary amount |

| currency | String | INR |



\### Example Request



```json

{

&#x20; "clientPaymentId": "11111111-1111-4111-8111-111111111111",

&#x20; "senderAccountId": "a2ae8da1-b1d0-4c1f-a069-6b6e5936d93b",

&#x20; "receiverAccountId": "b8b2fd7d-efc0-4675-b85e-e103fc6adba3",

&#x20; "amount": 1.00,

&#x20; "currency": "INR"

}

```



These account UUIDs refer to the deterministic benchmark fixtures. They must not be assumed to exist in an arbitrary development database.



Use a fresh client payment UUID for each new intended payment. Reuse the original UUID only when retrying that same payment.



\### Payment Response Fields



| Field | Description |

|---|---|

| transactionId | Server-side transaction UUID |

| clientPaymentId | Client payment UUID |

| senderAccountId | Sender UUID |

| receiverAccountId | Receiver UUID |

| amount | Transaction amount |

| currency | Transaction currency |

| status | Payment lifecycle status |

| rejectionCode | Business rejection reason, when applicable |

| createdAt | Creation timestamp |

| updatedAt | Last update timestamp |

| completedAt | Completion timestamp, when applicable |



\## 5. Payment Lifecycle



| Status | Meaning |

|---|---|

| PENDING | Payment has not reached a terminal outcome |

| SETTLED | Payment settlement completed |

| REJECTED | Payment was rejected by business rules |



A business rejection is a recorded payment outcome, not necessarily an HTTP error.



\## 6. HTTP Response Semantics



| HTTP Status | Meaning |

|---|---|

| 200 | Persisted settled or rejected outcome |

| 202 | Pending payment outcome |

| 400 | Invalid request |

| 404 | Required resource not found |

| 409 | Conflict, including conflicting payment identity reuse |



Clients must inspect the payment status in the response body rather than treating every HTTP 200 as a successful fund transfer.



\## 7. Idempotent Replays



Submitting the same payment identity with identical payment details returns the previously persisted transaction outcome.



Changing the amount or another hashed payment field while reusing the same payment identity returns HTTP 409 with the error code `IDEMPOTENCY\_CONFLICT`.



Previously rejected payments also retain their persisted rejection outcome.



\## 8. Insufficient Funds



A payment rejected because the sender lacks sufficient funds returns a persisted REJECTED status with the rejection code `INSUFFICIENT\_FUNDS`.



Rejected payments must not produce debit or credit ledger entries.



\## 9. Transaction Ledger



`GET /api/payments/{transactionId}/ledger`



A settled transaction is expected to have two matching ledger entries: one debit and one credit.



Each ledger entry includes its UUID, transaction reference, account reference, entry type, amount, currency, balance before settlement, balance after settlement and creation timestamp.



\## 10. Account Payment History



Example:



`GET /api/accounts/{accountId}/payments?direction=OUTGOING\&page=0\&size=20`



The incoming payment direction can be requested using `INCOMING`.



\## 11. Security Warning



The current payment endpoints do not implement production-grade authentication or sender authorization.



Do not expose them publicly or connect them to actual financial accounts.



All payment requests must use synthetic local fixtures.
