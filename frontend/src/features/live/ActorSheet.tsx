import { useEffect, useState } from 'react';
import { useFieldArray, useForm } from 'react-hook-form';
import { zodResolver } from '@hookform/resolvers/zod';
import { api, ApiError } from '../../shared/api/http';
import type { GameClient } from '../../shared/realtime/gameClient';
import { useLive, type ActorFull } from '../../shared/stores/liveStore';
import { ABILITIES, ABILITY_LABEL, SKILLS, actorFormSchema, mod, signed, toForm, toPatch, type ActorForm } from './actorSchema';

/** Ficha de personaje: edición validada (RHF + Zod) con control de versión (PATCH Merge Patch). */
export function ActorSheet({ actorId, client }: { actorId: string; client: GameClient }) {
  const full = useLive((s) => s.actorsFull[actorId]);
  const summary = useLive((s) => s.actors[actorId]);
  const selfId = useLive((s) => s.selfId);
  const role = useLive((s) => s.role);
  const members = useLive((s) => s.members);
  const close = useLive((s) => s.openActor);
  const setActorFull = useLive((s) => s.setActorFull);

  const canEdit = !!full && (role === 'master' || (full.type === 'pc' && full.ownerId === selfId));
  const [error, setError] = useState<string[] | null>(null);
  const [conflict, setConflict] = useState<ActorFull | null>(null);
  const [saved, setSaved] = useState(false);

  const form = useForm<ActorForm>({
    resolver: zodResolver(actorFormSchema),
    defaultValues: full ? toForm(full.name, full.data) : undefined,
  });
  const { register, handleSubmit, control, reset, watch, formState: { errors, isDirty, isSubmitting } } = form;
  const inventory = useFieldArray({ control, name: 'inventory' });
  const spells = useFieldArray({ control, name: 'spells' });

  // Si la ficha cambió en el servidor (otra pestaña o el máster) mientras no hay cambios locales, se recarga sola.
  const version = full?.version;
  useEffect(() => {
    if (full && !isDirty) reset(toForm(full.name, full.data));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [version]);

  if (!summary) return null;
  if (!full) {
    // Sin permiso para la ficha completa: solo el resumen público.
    return (
      <Modal onClose={() => close(null)} title={summary.name}>
        <p className="text-sm text-white/70">
          {summary.type === 'pc' ? 'Personaje' : summary.type === 'npc' ? 'PNJ' : 'Monstruo'}
          {summary.hp && ` · PG ${summary.hp.current}/${summary.hp.max}`}
          {summary.ac !== null && ` · CA ${summary.ac}`}
        </p>
        <p className="mt-2 text-xs text-white/40">El resto de la ficha es privado.</p>
      </Modal>
    );
  }
  const live = full;
  const abilities = watch('abilities');
  const prof = watch('proficiencyBonus');
  const owner = members.find((m) => m.userId === live.ownerId);

  async function onSubmit(values: ActorForm) {
    setError(null);
    setSaved(false);
    try {
      const updated = await api<ActorFull>(`/actors/${live.id}`, {
        method: 'PATCH',
        body: JSON.stringify({ version: live.version, name: values.name, data: toPatch(values) }),
      });
      setActorFull(updated);
      reset(toForm(updated.name, updated.data));
      setSaved(true);
    } catch (e) {
      if (e instanceof ApiError && e.status === 409 && e.body?.current) {
        setConflict(e.body.current as ActorFull); // alguien editó antes: se ofrece cargar la versión nueva
      } else if (e instanceof ApiError) {
        setError(e.fields?.length ? e.fields : [e.message]);
      } else {
        setError(['No se pudo conectar con el servidor.']);
      }
    }
  }

  async function changeOwner(ownerId: string) {
    setError(null);
    try {
      const updated = await api<ActorFull>(`/actors/${live.id}`, { method: 'PATCH', body: JSON.stringify({ version: live.version, ownerId }) });
      setActorFull(updated);
    } catch (e) {
      if (e instanceof ApiError && e.status === 409 && e.body?.current) setConflict(e.body.current as ActorFull);
      else setError([e instanceof ApiError ? e.message : 'No se pudo conectar con el servidor.']);
    }
  }

  const rollAbility = (_label: string, value: number) =>
    client.sendRoll(`d20${value >= 0 ? '+' : '-'}${Math.abs(value)}`, 'public', live.id);

  const input = 'w-full rounded bg-[#1d2029] px-2 py-1 outline-none disabled:opacity-70';
  const num = (name: Parameters<typeof register>[0]) => register(name, { valueAsNumber: true });
  const err = (m?: string) => (m ? <span className="text-xs text-red-400">{m}</span> : null);

  return (
    <Modal onClose={() => close(null)} title={live.name} wide>
      <form onSubmit={handleSubmit(onSubmit)} className="space-y-4 text-sm">
        <fieldset disabled={!canEdit || isSubmitting} className="space-y-4">
          <div className="grid grid-cols-2 gap-2 sm:grid-cols-4">
            <label className="col-span-2">Nombre<input className={input} {...register('name')} />{err(errors.name?.message)}</label>
            <label>Clase<input className={input} {...register('class')} /></label>
            <label>Raza<input className={input} {...register('race')} /></label>
            <label>Nivel<input type="number" className={input} {...num('level')} />{err(errors.level?.message)}</label>
            <label>Trasfondo<input className={input} {...register('background')} /></label>
            <label>Alineamiento<input className={input} {...register('alignment')} /></label>
            <div className="self-end text-xs text-white/60">
              Dueño
              {role === 'master' ? (
                <select className={input} value={live.ownerId ?? ''} disabled={isDirty}
                  title={isDirty ? 'Guarda los cambios antes de cambiar el dueño' : undefined}
                  onChange={(e) => e.target.value && void changeOwner(e.target.value)}>
                  <option value="">{owner ? '—' : 'Sin dueño'}</option>
                  {members.filter((m) => m.role !== 'spectator').map((m) => <option key={m.userId} value={m.userId}>{m.displayName}</option>)}
                </select>
              ) : <div className="text-sm text-white">{owner?.displayName ?? '—'}</div>}
            </div>
          </div>

          <div className="grid grid-cols-3 gap-2 sm:grid-cols-6">
            {ABILITIES.map((a) => (
              <div key={a} className="rounded bg-black/30 p-2 text-center">
                <div className="text-xs text-white/60">{ABILITY_LABEL[a]}</div>
                <input type="number" aria-label={ABILITY_LABEL[a]} className={`${input} text-center`} {...num(`abilities.${a}`)} />
                <button type="button" title="Tirar d20 con este modificador" className="mt-1 text-lg hover:text-sky-300"
                  onClick={() => rollAbility(a, mod(Number(abilities?.[a]) || 10))}>
                  {signed(mod(Number(abilities?.[a]) || 10))} 🎲
                </button>
                <label className="mt-1 flex items-center justify-center gap-1 text-xs text-white/60">
                  <input type="checkbox" {...register(`saves.${a}`)} /> salvación
                </label>
                {err(errors.abilities?.[a]?.message)}
              </div>
            ))}
          </div>

          <div className="grid grid-cols-3 gap-2 sm:grid-cols-6">
            <label>PG<input type="number" className={input} {...num('hpCurrent')} />{err(errors.hpCurrent?.message)}</label>
            <label>PG máx.<input type="number" className={input} {...num('hpMax')} /></label>
            <label>PG temp.<input type="number" className={input} {...num('hpTemp')} /></label>
            <label>CA<input type="number" className={input} {...num('ac')} />{err(errors.ac?.message)}</label>
            <label>Velocidad<input type="number" className={input} {...num('speed')} /></label>
            <label>Bono ini.<input type="number" className={input} {...num('initiativeBonus')} /></label>
            <label>Competencia<input type="number" className={input} {...num('proficiencyBonus')} /></label>
          </div>

          <details>
            <summary className="cursor-pointer font-semibold">Habilidades</summary>
            <div className="mt-2 grid grid-cols-1 gap-1 sm:grid-cols-2">
              {Object.entries(SKILLS).map(([key, s]) => {
                const level = watch(`skills.${key}`);
                const bonus = mod(Number(abilities?.[s.ability]) || 10) + (level === 'proficient' ? prof : level === 'expertise' ? prof * 2 : 0);
                return (
                  <div key={key} className="flex items-center gap-2">
                    <select className="rounded bg-[#1d2029] px-1 py-0.5" {...register(`skills.${key}`)}>
                      <option value="none">—</option>
                      <option value="proficient">Competente</option>
                      <option value="expertise">Pericia</option>
                    </select>
                    <span className="flex-1">{s.label} <span className="text-white/40">({ABILITY_LABEL[s.ability]})</span></span>
                    <button type="button" className="font-mono hover:text-sky-300" title="Tirar"
                      onClick={() => rollAbility(s.label, bonus)}>{signed(bonus)} 🎲</button>
                  </div>
                );
              })}
            </div>
          </details>

          <details>
            <summary className="cursor-pointer font-semibold">Conjuros ({spells.fields.length})</summary>
            <div className="mt-2 space-y-1">
              {spells.fields.map((f, i) => (
                <div key={f.id} className="flex items-center gap-1">
                  <input className={input} placeholder="Nombre" {...register(`spells.${i}.name`)} />
                  <input type="number" className="w-14 rounded bg-[#1d2029] px-1" title="Nivel" {...num(`spells.${i}.level`)} />
                  <label className="flex items-center gap-1 text-xs"><input type="checkbox" {...register(`spells.${i}.prepared`)} />prep.</label>
                  <button type="button" onClick={() => spells.remove(i)} aria-label="Quitar conjuro">✕</button>
                </div>
              ))}
              <button type="button" className="rounded bg-slate-700 px-2 py-1 text-xs" onClick={() => spells.append({ name: '', level: 0, prepared: false })}>+ Conjuro</button>
              {err(errors.spells?.root?.message)}
            </div>
          </details>

          <details>
            <summary className="cursor-pointer font-semibold">Inventario ({inventory.fields.length})</summary>
            <div className="mt-2 space-y-1">
              {inventory.fields.map((f, i) => (
                <div key={f.id} className="flex items-center gap-1">
                  <input className={input} placeholder="Objeto" {...register(`inventory.${i}.name`)} />
                  <input type="number" className="w-16 rounded bg-[#1d2029] px-1" title="Cantidad" {...num(`inventory.${i}.qty`)} />
                  <button type="button" onClick={() => inventory.remove(i)} aria-label="Quitar objeto">✕</button>
                </div>
              ))}
              <button type="button" className="rounded bg-slate-700 px-2 py-1 text-xs" onClick={() => inventory.append({ name: '', qty: 1 })}>+ Objeto</button>
            </div>
          </details>

          <label className="block">Notas (privadas)
            <textarea rows={3} className={input} {...register('notes')} />
          </label>
        </fieldset>

        {conflict && (
          <div role="alert" className="rounded bg-yellow-900/60 p-2 text-xs">
            La ficha cambió mientras la editabas (versión {conflict.version}).{' '}
            <button type="button" className="underline" onClick={() => { setActorFull(conflict); reset(toForm(conflict.name, conflict.data)); setConflict(null); }}>
              Cargar la versión nueva (se pierden tus cambios)
            </button>
          </div>
        )}
        {error && <ul role="alert" className="list-disc pl-5 text-xs text-red-400">{error.map((m) => <li key={m}>{m}</li>)}</ul>}
        {saved && !isDirty && <p className="text-xs text-green-400">Guardado.</p>}

        <div className="flex justify-end gap-2">
          <button type="button" className="rounded bg-slate-700 px-3 py-1 hover:bg-slate-600" onClick={() => close(null)}>Cerrar</button>
          {canEdit && (
            <button disabled={!isDirty || isSubmitting} className="rounded bg-sky-600 px-3 py-1 font-medium hover:bg-sky-500 disabled:opacity-50">
              {isSubmitting ? 'Guardando…' : 'Guardar'}
            </button>
          )}
        </div>
      </form>
    </Modal>
  );
}

function Modal({ title, onClose, children, wide }: { title: string; onClose: () => void; children: React.ReactNode; wide?: boolean }) {
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => e.key === 'Escape' && onClose();
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [onClose]);
  return (
    <div className="pointer-events-auto absolute inset-0 z-20 grid place-items-center bg-black/60 p-3" onMouseDown={(e) => e.target === e.currentTarget && onClose()}>
      <div role="dialog" aria-modal="true" aria-label={`Ficha de ${title}`}
        className={`max-h-full w-full overflow-y-auto rounded-lg bg-[#191c24] p-4 shadow-xl ${wide ? 'max-w-3xl' : 'max-w-sm'}`}>
        <h2 className="mb-3 text-lg font-semibold">{title}</h2>
        {children}
      </div>
    </div>
  );
}
