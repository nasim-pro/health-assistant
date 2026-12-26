import type { Metadata } from "next";
import "./styles.css";

export const metadata: Metadata = {
  title: "Pulse | Personal health",
  description: "A private dashboard for health data collected on your Android phone.",
};

export default function RootLayout({ children }: Readonly<{ children: React.ReactNode }>) {
  return <html lang="en"><body>{children}</body></html>;
}
