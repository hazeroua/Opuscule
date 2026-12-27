import Icon from './Icons'

export default function EditorToolbar({ format }) {
  const btn = (icon, before, after, title) => (
    <button
      key={icon}
      className="toolbar-btn"
      title={title}
      aria-label={title}
      onMouseDown={e => { e.preventDefault(); format(before, after) }}
    >
      <Icon name={icon} size={18} />
    </button>
  )

  return (
    <div className="editor-toolbar">
      <div className="toolbar-group">
        {btn('bold', '**', '**', 'Gras')}
        {btn('italic', '_', '_', 'Italique')}
        {btn('strike', '~~', '~~', 'Barré')}
      </div>
      <div className="toolbar-sep" />
      <div className="toolbar-group">
        {btn('h1', '# ', '', 'Titre 1')}
        {btn('h2', '## ', '', 'Titre 2')}
        {btn('h3', '### ', '', 'Titre 3')}
      </div>
      <div className="toolbar-sep" />
      <div className="toolbar-group">
        {btn('list', '- ', '', 'Liste')}
        {btn('listNumbers', '1. ', '', 'Liste numérotée')}
        {btn('quote', '> ', '', 'Citation')}
        {btn('code', '`', '`', 'Code inline')}
        {btn('codeBlock', '```\n', '\n```', 'Bloc de code')}
      </div>
      <div className="toolbar-sep" />
      <div className="toolbar-group">
        {btn('rule', '\n---\n', '', 'Séparateur')}
        <button
          className="toolbar-btn"
          title="Tableau"
          aria-label="Tableau"
          onMouseDown={e => {
            e.preventDefault()
            format('| Col 1 | Col 2 |\n| --- | --- |\n| ', ' | |', 'Tableau')
          }}
        ><Icon name="spreadsheet" size={18} /></button>
        <button
          className="toolbar-btn"
          title="Lien"
          aria-label="Lien"
          onMouseDown={e => {
            e.preventDefault()
            format('[', '](url)')
          }}
        ><Icon name="link" size={18} /></button>
        <button
          className="toolbar-btn"
          title="Lien wiki [[…]]"
          aria-label="Lien wiki [[…]]"
          onMouseDown={e => {
            e.preventDefault()
            format('[[', ']]')
          }}
        ><Icon name="wiki" size={18} /></button>
      </div>
    </div>
  )
}
