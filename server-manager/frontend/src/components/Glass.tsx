// 면(패널): 단색 표면 + 1px 테두리 (Opium Tasker 와 같은 모양). 예전 이름 Glass 를 그대로 씀
import { motion, type HTMLMotionProps } from "motion/react";
import { forwardRef } from "react";

type Props = HTMLMotionProps<"div"> & { strong?: boolean; interactive?: boolean };

export const Glass = forwardRef<HTMLDivElement, Props>(function Glass({ strong, interactive, className = "", ...props }, ref) {
  return <motion.div ref={ref} className={`surface ${strong ? "strong" : ""} ${className}`}
    whileHover={interactive ? { y: -2 } : undefined} whileTap={interactive ? { scale: 0.985 } : undefined} {...props} />;
});

export const fadeUp = {
  initial: { opacity: 0, y: 8 },
  animate: { opacity: 1, y: 0 },
  transition: { duration: 0.22, ease: "easeOut" as const },
};
