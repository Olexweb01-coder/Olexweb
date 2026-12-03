'use client'
// A password box with an eye button to show or hide what was typed. Every other prop goes to the <input> as before.
import { useState } from 'react'

const wrap = { position: 'relative', display: 'block', fontSize: 'inherit', fontWeight: 'inherit', color: 'inherit' }
const eye = { position: 'absolute', top: 0, bottom: 0, right: 4, width: 40, display: 'grid', placeItems: 'center', padding: 0, margin: 0, border: 0, background: 'none', color: 'inherit', opacity: 0.75, cursor: 'pointer' }
const icon = { width: 20, height: 20, fill: 'none', stroke: 'currentColor', strokeWidth: 1.8, strokeLinecap: 'round', strokeLinejoin: 'round' }

export default function PasswordInput({ style, ...props }) {
  const [show, setShow] = useState(false)
  return (
    <span style={wrap}>
      <input {...props} type={show ? 'text' : 'password'} style={{ ...style, paddingRight: 46 }} />
      <button type="button" style={eye} onMouseDown={(e) => e.preventDefault()} onClick={() => setShow((s) => !s)}
        aria-label={show ? 'Hide password' : 'Show password'} aria-pressed={show} title={show ? 'Hide password' : 'Show password'}>
        <svg viewBox="0 0 24 24" style={icon} aria-hidden="true">
          <path d="M2 12s3.6-7 10-7 10 7 10 7-3.6 7-10 7S2 12 2 12z" /><circle cx="12" cy="12" r="3" />
          {show ? <path d="M3 3l18 18" /> : null}
        </svg>
      </button>
    </span>
  )
}
