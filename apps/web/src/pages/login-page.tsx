import { FormEvent, useState } from "react";
import { useNavigate } from "react-router-dom";
import { apiFetch } from "../lib/api";

export function LoginPage() {
  const navigate = useNavigate();
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [error, setError] = useState<string | null>(null);
  const [isSubmitting, setIsSubmitting] = useState(false);

  async function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setError(null);
    setIsSubmitting(true);

    try {
      await apiFetch<{ user: unknown }>("/api/auth/login", {
        method: "POST",
        body: { email, password }
      });
      navigate("/app/inbox", { replace: true });
    } catch (caught) {
      setError(caught instanceof Error ? caught.message : "登录失败");
    } finally {
      setIsSubmitting(false);
    }
  }

  return (
    <main className="grid min-h-screen bg-[#fbfaf6] px-4 py-8 sm:grid-cols-[minmax(0,1fr)_26rem] sm:px-8">
      <section className="flex min-h-[42vh] flex-col justify-between border-b-2 border-[#1b1b1a] pb-6 sm:min-h-0 sm:border-b-0 sm:border-r-2 sm:pr-8">
        <div>
          <p className="font-mono text-[11px] font-bold uppercase tracking-[0.18em] text-[#5c5550]">Personal day index</p>
          <h1 className="mt-4 text-6xl font-black leading-none tracking-normal text-[#1b1b1a] sm:text-7xl">Cadence</h1>
        </div>
        <p className="max-w-md text-sm leading-6 text-[#5c5550]">
          登录你的个人节律工作台。任务、日期、提醒和复盘会被整理成一张每天可读的计划表。
        </p>
      </section>

      <section className="w-full pt-6 sm:flex sm:items-center sm:pl-8 sm:pt-0">
        <div className="w-full">
          <div className="mb-6 border-b border-[#d8d2c2] pb-4">
            <p className="font-mono text-[11px] font-bold uppercase tracking-[0.18em] text-[#5c5550]">Admin access</p>
            <h2 className="mt-3 text-3xl font-black leading-none text-[#1b1b1a]">登录</h2>
        </div>

        <form className="space-y-5" onSubmit={handleSubmit}>
          <div className="space-y-2">
            <label className="block font-mono text-[11px] font-bold uppercase tracking-[0.18em] text-[#5c5550]" htmlFor="email">
              邮箱
            </label>
            <input
              id="email"
              name="email"
              type="email"
              autoComplete="email"
              required
              value={email}
              onChange={(event) => setEmail(event.target.value)}
              className="h-11 w-full border border-[#d8d2c2] bg-transparent px-3 text-sm font-semibold text-[#1b1b1a] outline-none transition focus:border-[#1b1b1a]"
            />
          </div>

          <div className="space-y-2">
            <label className="block font-mono text-[11px] font-bold uppercase tracking-[0.18em] text-[#5c5550]" htmlFor="password">
              密码
            </label>
            <input
              id="password"
              name="password"
              type="password"
              autoComplete="current-password"
              required
              value={password}
              onChange={(event) => setPassword(event.target.value)}
              className="h-11 w-full border border-[#d8d2c2] bg-transparent px-3 text-sm font-semibold text-[#1b1b1a] outline-none transition focus:border-[#1b1b1a]"
            />
          </div>

          {error ? (
            <p role="alert" className="border border-[#a6300e] bg-[#fff4ee] px-3 py-2 text-sm font-semibold text-[#a6300e]">
              {error}
            </p>
          ) : null}

          <button
            type="submit"
            disabled={isSubmitting}
            className="h-11 w-full border border-[#1b1b1a] bg-[#1b1b1a] px-4 text-sm font-bold text-[#fbfaf6] transition hover:bg-[#a6300e] disabled:cursor-not-allowed disabled:border-[#d8d2c2] disabled:bg-[#d8d2c2] disabled:text-[#5c5550]"
          >
            {isSubmitting ? "登录中" : "登录"}
          </button>
        </form>
        </div>
      </section>
    </main>
  );
}
