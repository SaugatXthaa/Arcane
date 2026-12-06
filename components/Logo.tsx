import Link from "next/link";

/** ARCANE wordmark: generic play-glyph + text, drawn in code (no external assets). */
export default function Logo({ size = 24 }: { size?: number }) {
  return (
    <Link href="/" className="flex select-none items-center gap-1" aria-label="ARCANE Home">
      <span className="flex h-[26px] w-[36px] items-center justify-center rounded-md bg-brand">
        <svg width={size * 0.7} height={size * 0.7} viewBox="0 0 24 24" fill="white">
          <path d="M8 5.5v13l11-6.5-11-6.5z" />
        </svg>
      </span>
      <span className="text-[20px] font-medium leading-none tracking-tighter">
        ARCANE
        <sup className="ml-0.5 text-[9px] font-normal tracking-normal text-txt2">web</sup>
      </span>
    </Link>
  );
}
