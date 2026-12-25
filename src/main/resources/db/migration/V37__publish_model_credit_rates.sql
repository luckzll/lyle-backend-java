-- CNY 0.005 per point at list price. Rates are microcredits per token:
-- 1 CNY per million tokens = 200 microcredits per token.
-- Source: Bailian Beijing, Volcengine Ark standard online inference.
-- Qwen4 Max cache hits use a platform rate of 5% pending account-specific pricing.
-- Preserve previous pricing versions and historical settlements.
INSERT INTO billing_usage_pricing_version (
  id, version_code, rules_json, status, effective_from, effective_until, created_at, published_at
) VALUES (
  -37201, 'LYLE_MODEL_CNY_20261225',
  '{
    "LLM_TEXT":{"unit":1000,"creditMicros":1000000,"minimum":1000000,"models":{
      "qwen3.8-flash":{"input":160,"output":540,"cacheRead":20,"cacheWrite":250},
      "qwen4-max":{"input":2000,"output":6000,"cacheRead":100,"cacheWrite":2500},
      "qwen4-35b-a3b":{"input":80,"output":480,"cacheRead":4,"cacheWrite":100},
      "deepseek-v4.1-flash":{"input":200,"output":800,"cacheRead":4,"cacheWrite":200,"peak":{"startHour":8,"endHour":22,"input":400,"output":1600,"cacheRead":8,"cacheWrite":400}},
      "kimi-k3.1-pro":{"input":2600,"output":13600,"cacheRead":260,"cacheWrite":2600},
      "glm-5.4":{"input":1600,"output":5600,"cacheRead":400,"cacheWrite":1600},
      "glm-5.3-prime":{"input":3200,"output":11200,"cacheRead":800,"cacheWrite":3200},
      "kimi-k2.7-code":{"input":1300,"output":5400,"cacheRead":260,"cacheWrite":1625},
      "qwen3-coder-flash":{"input":200,"output":800,"cacheRead":40,"cacheWrite":250,"tiers":[{"above":32768,"input":300,"output":1200,"cacheRead":60,"cacheWrite":375},{"above":131072,"input":500,"output":2000,"cacheRead":100,"cacheWrite":625},{"above":262144,"input":1000,"output":5000,"cacheRead":200,"cacheWrite":1250}]},
      "qwen3.7-flash":{"input":40,"output":160,"cacheRead":8,"cacheWrite":50,"tiers":[{"above":32768,"input":120,"output":480,"cacheRead":24,"cacheWrite":150},{"above":262144,"input":240,"output":960,"cacheRead":48,"cacheWrite":300}]},
      "qwen3.7-plus":{"input":400,"output":1600,"cacheRead":80,"cacheWrite":500,"tiers":[{"above":262144,"input":1200,"output":4800,"cacheRead":240,"cacheWrite":1500}]},
      "qwen3.8-max":{"input":2400,"output":7200,"cacheRead":300,"cacheWrite":3000},
      "deepseek-v4-pro":{"input":2400,"output":4800,"cacheRead":200,"cacheWrite":2400},
      "kimi-k3":{"input":4000,"output":20000,"cacheRead":400,"cacheWrite":4000},
      "qwen-flash":{"input":30,"output":300,"cacheRead":6,"cacheWrite":37.6,"tiers":[{"above":131072,"input":120,"output":1200,"cacheRead":24,"cacheWrite":150},{"above":262144,"input":240,"output":2400,"cacheRead":48,"cacheWrite":300}]},
      "qwen3.5-flash":{"input":40,"output":400,"cacheRead":4,"cacheWrite":50,"tiers":[{"above":131072,"input":160,"output":1600,"cacheRead":16,"cacheWrite":200},{"above":262144,"input":240,"output":2400,"cacheRead":24,"cacheWrite":300}]}
    }},
    "LLM_VISION":{"unit":1000,"creditMicros":2000000,"minimum":2000000,"models":{
      "doubao-seed-2-0-pro-260215":{"input":640,"output":3200,"cacheRead":128,"cacheWrite":640,"tiers":[{"above":32768,"input":960,"output":4800,"cacheRead":192,"cacheWrite":960},{"above":131072,"input":1920,"output":9600,"cacheRead":384,"cacheWrite":1920}]}
    }},
    "EMBEDDING":{"unit":1000,"creditMicros":200000,"minimum":200000},
    "RERANK":{"unit":1000,"creditMicros":200000,"minimum":200000},
    "IMAGE_GENERATION":{"unit":1,"creditMicros":50000000,"minimum":50000000}
  }',
  'PUBLISHED', CURRENT_TIMESTAMP(6), NULL, CURRENT_TIMESTAMP(6), CURRENT_TIMESTAMP(6)
);
