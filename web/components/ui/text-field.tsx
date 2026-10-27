import { useId, type ComponentProps } from "react";
import { cn } from "@/lib/cn";

type TextFieldProps = ComponentProps<"input"> & { label: string; error?: string; hint?: string };

/** 한 줄 입력칸: 비어 있음·입력함·오류·비활성. */
export function TextField({ label, error, hint, className, id, ...props }: TextFieldProps) {
  const generated = useId();
  const inputId = id ?? generated;
  const messageId = `${inputId}-message`;
  const message = error ?? hint;
  return (
    <div className={cn("flex flex-col gap-xs", className)}>
      <label htmlFor={inputId} className="text-label text-text-strong">
        {label}
      </label>
      <input
        id={inputId}
        aria-invalid={error ? true : undefined}
        aria-describedby={message ? messageId : undefined}
        className={cn(
          "h-admin-row rounded-inset bg-field px-lg text-body text-text-primary outline-none placeholder:text-text-disabled focus:ring-2 focus:ring-primary-start disabled:text-text-disabled",
          error ? "ring-2 ring-danger-end" : null,
        )}
        {...props}
      />
      {message ? (
        <p
          id={messageId}
          className={cn("text-caption", error ? "text-caution-text" : "text-text-secondary")}
        >
          {message}
        </p>
      ) : null}
    </div>
  );
}
