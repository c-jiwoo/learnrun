"use client";

import { useEffect, useRef, type ReactNode } from "react";

type DialogProps = {
  open: boolean;
  title: string;
  onClose: () => void;
  children: ReactNode;
};

/** 브라우저 기본 dialog(모달). Esc와 바깥 영역은 닫기로 처리한다. */
export function Dialog({ open, title, onClose, children }: DialogProps) {
  const ref = useRef<HTMLDialogElement>(null);
  useEffect(() => {
    const dialog = ref.current;
    if (!dialog) return;
    if (open && !dialog.open) dialog.showModal();
    if (!open && dialog.open) dialog.close();
  }, [open]);
  return (
    <dialog
      ref={ref}
      aria-label={title}
      onClose={onClose}
      onClick={(event) => {
        if (event.target === ref.current) onClose();
      }}
      className="m-auto w-admin-dialog rounded-card bg-surface p-card text-text-primary shadow-card backdrop:bg-inverse-surface/40"
    >
      <h2 className="mb-lg text-title">{title}</h2>
      {children}
    </dialog>
  );
}
