/** @type {import('tailwindcss').Config} */
export default {
  content: ["./index.html", "./src/**/*.{ts,tsx}"],
  theme: {
    extend: {
      colors: {
        navy: "#19324D",
        steel: "#315A7D",
        page: "#F5F7FA",
        ink: "#263445",
        muted: "#687789",
        line: "#DCE3EA",
        success: "#27845B",
        warn: "#C58A2B",
      },
      fontFamily: {
        sans: ["Inter", "Segoe UI", "system-ui", "-apple-system", "Roboto", "sans-serif"],
      },
    },
  },
  plugins: [],
};
