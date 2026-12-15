// Adım/test satırında testin hangi projeden geldiğini gösteren küçük etiket.
export default function StepProject({ name }: { name: string | undefined }) {
  if (!name) return null
  return <span className="badge badge-subtle-neutral whitespace-nowrap">{name}</span>
}
