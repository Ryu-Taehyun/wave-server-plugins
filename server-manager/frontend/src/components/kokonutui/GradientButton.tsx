/**
 * @author: @dorianbaffier
 * @description: Gradient Button
 * @version: 1.1.0
 * @date: 2025-06-26
 * @license: MIT
 * @website: https://kokonutui.com
 * @github: https://github.com/kokonut-labs/kokonutui
 */

import type { ComponentProps } from "react";

// Adapted from KokonutUI's layered Gradient Button for the app's theme tokens.
export default function GradientButton({ children, className = "", type = "button", ...props }: ComponentProps<"button">) {
  return (
    <button {...props} type={type} className={`btn k-gradient ${className}`}>
      <span aria-hidden="true" className="k-gradient-surface" />
      <span aria-hidden="true" className="k-gradient-wash" />
      <span aria-hidden="true" className="k-gradient-sheen" />
      <span className="k-action-content">{children}</span>
    </button>
  );
}
