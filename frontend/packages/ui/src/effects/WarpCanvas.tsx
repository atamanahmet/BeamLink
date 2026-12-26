import { useEffect, useRef, useState } from "react";
import { createWarp, type WarpEngine } from "./createWarp.ts";

export type WarpCanvasProps = {
  active: boolean;
  trailColor: string;
  coreColor: string;
};

/**
 * Thin React wrapper around the plain warp engine.
 */
export function WarpCanvas({
  active,
  trailColor,
  coreColor,
}: WarpCanvasProps) {
  const canvasRef = useRef<HTMLCanvasElement | null>(null);
  const engineRef = useRef<WarpEngine | null>(null);
  const [initialColors] = useState(() => ({ trailColor, coreColor }));

  useEffect(() => {
    const canvas = canvasRef.current;
    if (!canvas) {
      return;
    }
    const engine = createWarp(canvas, initialColors);
    engineRef.current = engine;
    return () => {
      engine.destroy();
      engineRef.current = null;
    };
  }, [initialColors]);

  useEffect(() => {
    if (active) {
      engineRef.current?.start();
    } else {
      engineRef.current?.stop();
    }
  }, [active]);

  useEffect(() => {
    engineRef.current?.setColors(trailColor, coreColor);
  }, [trailColor, coreColor]);

  return (
    <canvas
      ref={canvasRef}
      style={{
        position: "absolute",
        inset: 0,
        zIndex: 0,
        pointerEvents: "none",
      }}
    />
  );
}
