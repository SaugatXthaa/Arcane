"use client";

import { useState } from "react";
import { PageHeader, SettingsRow, Toggle } from "@/components/ui";
import { useSettings, useUI } from "@/lib/stores";
import { tFor } from "@/lib/i18n";
import { haptic } from "@/lib/format";
import { apiBase } from "@/lib/shell";

interface DnsTestResult {
  ok: boolean;
  results: Array<{ host: string; ok: boolean; ms: number; ip: string | null; detail: string }>;
}

/** Settings › Network & DNS — Anti-block DNS (xdp.es DoH), OFF by default. */
export default function NetworkSettingsPage() {
  const { settings, update } = useSettings();
  const t = tFor(settings.language);
  const showToast = useUI((s) => s.showToast);
  const [testing, setTesting] = useState(false);
  const [result, setResult] = useState<DnsTestResult | null>(null);

  const runTest = async () => {
    setTesting(true);
    setResult(null);
    try {
      const res = await fetch(`${apiBase()}/api/dns-test`, { signal: AbortSignal.timeout(30000) });
      const json = (await res.json()) as DnsTestResult;
      setResult(json);
      showToast(json.ok ? t("settings_dns_ok") : t("settings_dns_fail"));
    } catch {
      setResult({ ok: false, results: [] });
      showToast(t("settings_dns_fail"));
    } finally {
      setTesting(false);
    }
  };

  return (
    <div className="mx-auto max-w-[640px] px-3 pb-10 sm:px-4">
      <PageHeader title={t("settings_network")} />
      <div className="overflow-hidden rounded-2xl">
        <SettingsRow
          first
          last
          title={t("settings_anti_block")}
          summary={t("settings_anti_block_desc")}
          right={
            <Toggle
              checked={settings.antiBlockDns}
              onChange={(v) => {
                haptic();
                update({ antiBlockDns: v });
              }}
              label={t("settings_anti_block")}
            />
          }
        />
      </div>

      <button
        onClick={runTest}
        disabled={testing}
        className="mt-4 w-full rounded-full bg-surface py-3 text-sm font-medium hover:bg-surface2 disabled:opacity-60"
      >
        {testing ? t("settings_dns_testing") : t("settings_dns_test")}
      </button>

      {result && (
        <div className="mt-3 rounded-2xl bg-surface p-4 text-sm">
          {result.results.length === 0 ? (
            <p className="text-txt2">{t("settings_dns_fail")}</p>
          ) : (
            result.results.map((r) => (
              <div key={r.host} className="flex items-center justify-between py-1">
                <span className="font-medium">{r.host}</span>
                <span className={r.ok ? "text-[#2e9e4f]" : "text-[#e5484d]"}>
                  {r.ok ? `✓ ${r.ip} (${r.ms} ms)` : "✗ " + r.detail.slice(0, 40)}
                </span>
              </div>
            ))
          )}
          <p className="mt-2 text-xs text-txt2">{t("settings_anti_block_desc")}</p>
        </div>
      )}
    </div>
  );
}
