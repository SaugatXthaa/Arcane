import type { MouseEvent as ReactMouseEvent, TouchEvent as ReactTouchEvent } from "react";

/**
 * iOS/WebView-proof tap handling for player controls and menus.
 *
 * On packaged shells (iOS WKWebView standalone, some Android System WebView
 * builds) the synthesized `click` that follows a touch can be swallowed when
 * the DOM mutates between pointerup and click — a timer-driven React
 * re-render, the controls fade, a sibling's state flips — and the tap then
 * looks completely dead even though the button was visibly pressed. That is
 * the "settings show but nothing can be pressed / play-pause does nothing"
 * report from the app while the same UI works in the browser.
 *
 * This helper activates the handler directly on `touchend` (preventDefault
 * also suppresses the synthesized click, so the action never double-fires)
 * and keeps `onClick` for mouse/desktop users.
 */
export function tapProps(onTap: (e: ReactMouseEvent<HTMLElement>) => void): {
  onClick: (e: ReactMouseEvent<HTMLElement>) => void;
  onTouchEnd: (e: ReactTouchEvent<HTMLElement>) => void;
} {
  let touchFired = false;
  return {
    onClick: (e) => {
      if (touchFired) {
        // belt & braces: some builds still deliver click after a handled touch
        touchFired = false;
        return;
      }
      e.stopPropagation();
      onTap(e);
    },
    onTouchEnd: (e) => {
      if (e.changedTouches.length !== 1) return; // multi-finger / gesture end
      e.preventDefault();
      e.stopPropagation();
      touchFired = true;
      setTimeout(() => {
        touchFired = false;
      }, 400);
      onTap(e as unknown as ReactMouseEvent<HTMLElement>);
    },
  };
}
