import { useId, type ComponentProps } from "react";
import { cn } from "@/lib/cn";

type SelectFieldProps = ComponentProps<"select"> & {
  label: string;
  options: readonly { value: string; label: string }[];
};

/** 목록에서 하나 고르는 칸. 모양은 TextField와 같다. */
export function SelectField({ label, options, className, id, ...props }: SelectFieldProps) {
  const generated = useId();
  const selectId = id ?? generated;
  return (
    <div className={cn("flex flex-col gap-xs", className)}>
      <label htmlFor={selectId} className="text-label text-text-strong">
        {label}
      </label>
      <select
        id={selectId}
        className="h-admin-row rounded-inset bg-field px-lg text-body text-text-primary outline-none focus:ring-2 focus:ring-primary-start"
        {...props}
      >
        {options.map((option) => (
          <option key={option.value} value={option.value}>
            {option.label}
          </option>
        ))}
      </select>
    </div>
  );
}
