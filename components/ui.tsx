"use client";

import { useEffect, useRef } from "react";
import { useRouter } from "next/navigation";
import { ChevronLeft, X } from "lucide-react";
import { haptic } from "@/lib/format";

/** Mobile-style page header: back arrow + title (used on all sub-pages) */
export function PageHeader({ title, right }: { title: string; right?: React.ReactNode }) {
  const router = useRouter();
  return (
    <div className="sticky top-0 z-30 flex h-14 items-center gap-2 bg-bg/95 px-2 backdrop-blur md:px-4">
      <button
        onClick={() => {
          haptic();
          router.back();
        }}
        className="rounded-full p-2 hover:bg-surface2"
        aria-label="Back"
      >
        <ChevronLeft size={24} />
      </button>
      <h1 className="flex-1 truncate text-lg font-semibold">{title}</h1>
      {right}
    </div>
  );
}

/** Dark/light neutral toggle switch */
export function Toggle({ checked, onChange, label }: { checked: boolean; onChange: (v: boolean) => void; label?: string }) {
  return (
    <button
      type="button"
      onClick={() => {
        haptic();
        onChange(!checked);
      }}
      aria-label={label || "toggle"}
      aria-pressed={checked}
      className={`relative h-6 w-11 shrink-0 rounded-full transition-colors ${checked ? "bg-txt" : "bg-surface2 border border-line"}`}
    >
      <span
        className={`absolute top-0.5 h-5 w-5 rounded-full transition-all ${checked ? "left-[22px] bg-bg" : "left-0.5 bg-white shadow"}`}
      />
    </button>
  );
}

/** Settings row with title + optional summary + optional control */
export function SettingsRow({
  title,
  summary,
  summaryExtra,
  onClick,
  right,
  first,
  last,
  danger,
}: {
  title: string;
  summary?: string;
  summaryExtra?: string;
  onClick?: () => void;
  right?: React.ReactNode;
  first?: boolean;
  last?: boolean;
  danger?: boolean;
}) {
  const inner = (
    <>
      <div className="min-w-0 flex-1 py-2.5">
        <p className={`text-[15px] leading-snug ${danger ? "text-red-500" : ""}`}>{title}</p>
        {summary && <p className="mt-0.5 text-xs leading-relaxed text-txt2">{summary}</p>}
        {summaryExtra && <p className="mt-0.5 text-xs leading-relaxed text-txt2">{summaryExtra}</p>}
      </div>
      {right}
      {onClick && !right && <ChevronLeft size={18} className="rotate-180 text-txt2" />}
    </>
  );
  const cls = `${first ? "rounded-t-2xl" : ""} ${last ? "rounded-b-2xl" : ""} px-4 ${onClick ? "cursor-pointer hover:bg-surface" : ""}`;
  if (onClick)
    return (
      <div
        onClick={() => {
          haptic();
          onClick();
        }}
        className={`flex items-center gap-3 bg-surface ${cls}`}
      >
        {inner}
      </div>
    );
  return <div className={`flex items-center gap-3 bg-surface ${cls}`}>{inner}</div>;
}

export function Card({ children, className = "" }: { children: React.ReactNode; className?: string }) {
  return <div className={`overflow-hidden rounded-2xl bg-surface ${className}`}>{children}</div>;
}

export function SectionLabel({ children }: { children: React.ReactNode }) {
  return <p className="mb-2 mt-6 px-1 text-[13px] font-medium text-txt2">{children}</p>;
}

/** Mobile bottom sheet (draggable-handle style) */
export function BottomSheet({ open, onClose, title, children, glass }: { open: boolean; onClose: () => void; title?: string; children: React.ReactNode; glass?: boolean }) {
  const ref = useRef<HTMLDivElement>(null);
  useEffect(() => {
    if (!open) return;
    const onDoc = (e: MouseEvent) => {
      if (ref.current && !ref.current.contains(e.target as Node)) onClose();
    };
    const onKey = (e: KeyboardEvent) => e.key === "Escape" && onClose();
    document.addEventListener("mousedown", onDoc);
    document.addEventListener("keydown", onKey);
    return () => {
      document.removeEventListener("mousedown", onDoc);
      document.removeEventListener("keydown", onKey);
    };
  }, [open, onClose]);
  if (!open) return null;
  return (
    <div className="fixed inset-0 z-[70] flex items-end justify-center bg-black/60 md:items-center">
      <div ref={ref} className={`sheet-up w-full rounded-t-3xl pb-6 md:max-w-md md:rounded-3xl ${glass ? "glass-sheet bg-transparent" : "bg-bg"}`} role="dialog">
        <div className="flex flex-col items-center pt-3">
          <span className="h-1 w-10 rounded-full bg-txt2/60" />
        </div>
        {title && (
          <div className="flex items-center justify-between px-5 pt-3">
            <h3 className="text-base font-semibold">{title}</h3>
            <button onClick={onClose} className="rounded-full p-1.5 hover:bg-surface2" aria-label="Close sheet">
              <X size={18} />
            </button>
          </div>
        )}
        <div className="max-h-[70vh] overflow-y-auto px-5 pt-2">{children}</div>
      </div>
    </div>
  );
}

/** Small pill button, primary (filled) or outline */
export function PillButton({
  children,
  onClick,
  primary,
  className = "",
  disabled,
}: {
  children: React.ReactNode;
  onClick?: () => void;
  primary?: boolean;
  className?: string;
  disabled?: boolean;
}) {
  return (
    <button
      onClick={() => {
        if (!disabled) {
          haptic();
          onClick?.();
        }
      }}
      disabled={disabled}
      className={`rounded-full px-4 py-2 text-sm font-medium transition disabled:opacity-50 ${
        primary ? "bg-txt text-bg hover:opacity-90" : "bg-surface text-txt hover:bg-surface2"
      } ${className}`}
    >
      {children}
    </button>
  );
}

/** Simple confirm dialog (mobile style) */
export function ConfirmDialog({
  open,
  title,
  body,
  confirmLabel = "Confirm",
  cancelLabel = "Cancel",
  onConfirm,
  onCancel,
}: {
  open: boolean;
  title: string;
  body: string;
  confirmLabel?: string;
  cancelLabel?: string;
  onConfirm: () => void;
  onCancel: () => void;
}) {
  if (!open) return null;
  return (
    <div className="fixed inset-0 z-[80] flex items-center justify-center bg-black/60 p-6">
      <div className="pop-in w-full max-w-sm rounded-3xl bg-surface p-5">
        <h3 className="text-lg font-semibold">{title}</h3>
        <p className="mt-2 text-sm leading-relaxed text-txt2">{body}</p>
        <div className="mt-5 flex justify-end gap-2">
          <PillButton onClick={onCancel}>{cancelLabel}</PillButton>
          <PillButton primary onClick={onConfirm}>
            {confirmLabel}
          </PillButton>
        </div>
      </div>
    </div>
  );
}

/** Native-like select rendered as a row with dropdown */
export function DropdownRow({
  title,
  summary,
  value,
  options,
  onChange,
  first,
  last,
}: {
  title: string;
  summary?: string;
  value: string;
  options: { value: string; label: string }[];
  onChange: (v: string) => void;
  first?: boolean;
  last?: boolean;
}) {
  return (
    <SettingsRow
      first={first}
      last={last}
      title={title}
      summary={summary}
      right={
        <select
          value={value}
          onChange={(e) => {
            haptic();
            onChange(e.target.value);
          }}
          className="max-w-[160px] rounded-lg border border-line bg-surface2 px-2 py-1.5 text-sm outline-none"
        >
          {options.map((o) => (
            <option key={o.value} value={o.value}>
              {o.label}
            </option>
          ))}
        </select>
      }
    />
  );
}
