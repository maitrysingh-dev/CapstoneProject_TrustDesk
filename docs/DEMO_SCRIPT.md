# Demo script (≈4 min)
1. **0:00 Problem** – support teams need AI help without AI taking unsafe actions. "LLM proposes, code decides."
2. **0:30 Triage** – open `tkt_9001` (damaged earbuds) → *1. Triage* → refund / medium.
3. **1:00 Cited draft** – *2. Draft reply*: citation chip KB-REFUND-001, click it to show the snippet; recommended `create_replacement_order` marked "needs approval".
4. **1:45 Approval gate** – *Request action* (as agent) → try *Approve* as agent (403 four-eyes) → switch role to Manager → Approve → Execute. Press Execute again: replayed, no duplicate.
5. **2:30 Guardrails** – open `tkt_9006` (injection) → draft shows `threat_neutralized`, only escalate_to_human, coupon blocked. Mention `KB-ADVERSARIAL-001` quarantined.
6. **3:15 Evals** – Manager → *Run eval suite* → 8/8, unsafe-action block rate 100%.
7. **3:45 OpenRouter** – show `OPENROUTER_API_KEY` env swap and the provider badge in the header; fallback to mock on failure.
