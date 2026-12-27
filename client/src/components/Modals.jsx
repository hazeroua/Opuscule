import { useEffect, useRef, useState } from 'react'
import { useApp } from '../context/useApp'
import { createGraphMarkdown } from '../utils/graphFile'
import { createQuestionnaireJson } from '../utils/questionnaireFile'
import { createDefinitionsJson } from '../utils/definitionsFile'
import { createSpreadsheetJson } from '../utils/spreadsheetFile'
import { createActorNetworkJson } from '../utils/actorNetworkFile'
import { createNotebookJson } from '../utils/notebookFile'
import * as api from '../api'
import ShareModal from './ShareModal'
import Icon from './Icons'

function shouldAutoFocus() {
  return true
}

function useModalFocus() {
  const ref = useRef(null)
  useEffect(() => {
    const id = requestAnimationFrame(() => ref.current?.focus())
    return () => cancelAnimationFrame(id)
  }, [])
  return ref
}

export default function Modals() {
  const { modal, hideModal } = useApp()
  if (!modal) return null

  const props = { modal, hideModal }

  return (
    <div className="modal-overlay" data-focus-layer onClick={e => e.target === e.currentTarget && hideModal()}>
      {modal.type === 'new-file' && <NewFileModal {...props} />}
      {modal.type === 'new-notebook' && <NewNotebookModal {...props} />}
      {modal.type === 'note-to-notebook' && <NoteToNotebookModal {...props} />}
      {modal.type === 'new-graph' && <NewGraphModal {...props} />}
      {modal.type === 'new-actor-network' && <NewActorNetworkModal {...props} />}
      {modal.type === 'new-questionnaire' && <NewQuestionnaireModal {...props} />}
      {modal.type === 'new-definitions' && <NewDefinitionsModal {...props} />}
      {modal.type === 'new-spreadsheet' && <NewSpreadsheetModal {...props} />}
      {modal.type === 'new-folder' && <NewFolderModal {...props} />}
      {modal.type === 'lock-folder' && <LockFolderModal {...props} />}
      {modal.type === 'decrypt-folder' && <DisableEncryptionModal {...props} />}
      {modal.type === 'export-vault' && <ExportVaultModal {...props} />}
      {modal.type === 'account' && <AccountModal {...props} />}
      {modal.type === 'share-file' && <ShareModal {...props} />}
    </div>
  )
}

function NoteToNotebookModal({ modal, hideModal }) {
  const { loadTree, openFile, toast } = useApp()
  const [converting, setConverting] = useState(false)
  async function convert(continuous) {
    setConverting(true)
    try {
      const { createNotebookFromNote } = await import('../utils/notebookFromNote')
      const file = await createNotebookFromNote(modal.data.note || await api.getFile(modal.data.id), continuous)
      await loadTree()
      await openFile(file.id)
      hideModal()
      toast(`Carnet « ${file.name.replace(/\.json$/i, '')} » créé. La note est conservée.`, 'success', 'drop')
    } catch (error) { toast(error.message, 'error'); setConverting(false) }
  }
  return <div className="modal" role="dialog" aria-label="Transformer en carnet">
    <div className="modal-header"><h3>Transformer en carnet</h3><button className="icon-btn" aria-label="Fermer" onClick={hideModal}><Icon name="close" size={15} /></button></div>
    <div className="modal-body">
      <p className="modal-hint">Les titres, le code et les citations gardent les couleurs de l’aperçu. La note ne change pas.</p>
      {[[true, 'Feuille continue', 'Tout sur une seule longue feuille, sans coupure'], [false, 'Plusieurs pages', 'Des feuilles à tourner, comme un cahier']].map(([continuous, label, detail]) =>
        <button key={label} type="button" className="modal-choice" disabled={converting} onClick={() => convert(continuous)}><strong>{label}</strong><span>{detail}</span></button>)}
      {converting && <p className="modal-hint" role="status">Conversion…</p>}
    </div>
  </div>
}

function NewNotebookModal({ modal, hideModal }) {
  const { loadTree, openFile, toast } = useApp()
  const [name, setName] = useState('')
  const [submitting, setSubmitting] = useState(false)
  const inputRef = useModalFocus()
  async function submit(event) {
    event.preventDefault()
    const title = name.trim().replace(/\.json$/i, '')
    if (!title || submitting) return
    setSubmitting(true)
    try {
      const file = await api.createFile({ parent_id: modal.data?.parent_id || null, name: `${title}.json`, type: 'file', content: createNotebookJson(title) })
      await loadTree()
      await openFile(file.id)
      hideModal()
      toast(`Carnet « ${title} » créé`, 'success', 'drop')
    } catch (error) { toast(error.message, 'error'); setSubmitting(false) }
  }
  return <div className="modal"><div className="modal-header"><h3>Nouveau carnet</h3><button className="icon-btn" onClick={hideModal}><Icon name="close" size={15} /></button></div><form className="modal-body" onSubmit={submit}><input ref={inputRef} className="modal-input" value={name} onChange={event => setName(event.target.value)} placeholder="Nom du carnet" /><p className="modal-hint">Texte, photos et dessin au stylet dans un même fichier.</p><div className="modal-actions"><button className="btn-primary" disabled={!name.trim() || submitting}>Créer</button><button type="button" className="btn-ghost" onClick={hideModal}>Annuler</button></div></form></div>
}

function NewActorNetworkModal({ modal, hideModal }) {
  const { loadTree, openFile, toast } = useApp()
  const [name, setName] = useState('')
  const [submitting, setSubmitting] = useState(false)
  const inputRef = useModalFocus()

  const handleSubmit = async (event) => {
    event.preventDefault()
    if (!name.trim() || submitting) return
    setSubmitting(true)
    const baseName = name.trim().replace(/\.json$/i, '')
    try {
      const file = await api.createFile({
        parent_id: modal.data?.parent_id || null,
        name: `${baseName}.json`,
        type: 'file',
        content: createActorNetworkJson(baseName),
      })
      await loadTree()
      await openFile(file.id)
      hideModal()
      toast(`Réseau d’acteurs « ${baseName} » créé`, 'success', 'drop')
    } catch (error) {
      toast(error.message, 'error')
      setSubmitting(false)
    }
  }

  return (
    <div className="modal">
      <div className="modal-header"><h3>Nouveau réseau d’acteurs</h3><button className="icon-btn" onClick={hideModal}><Icon name="close" size={15} /></button></div>
      <form onSubmit={handleSubmit} className="modal-body">
        <input ref={inputRef} autoFocus={shouldAutoFocus()} className="modal-input" value={name} onChange={event => setName(event.target.value)} placeholder="Ex. Gouvernement français" />
        <p className="modal-hint">Crée un graphe JSON temporel de personnes, organisations et postes dont les titulaires changent selon l’année.</p>
        <div className="modal-actions"><button className="btn-primary" disabled={!name.trim() || submitting}>{submitting ? 'Création…' : 'Créer'}</button><button type="button" className="btn-ghost" onClick={hideModal}>Annuler</button></div>
      </form>
    </div>
  )
}

function NewSpreadsheetModal({ modal, hideModal }) {
  const { loadTree, openFile, toast } = useApp()
  const [name, setName] = useState('')
  const [importFile, setImportFile] = useState(null)
  const [submitting, setSubmitting] = useState(false)
  const inputRef = useModalFocus()

  const handleSubmit = async (event) => {
    event.preventDefault()
    if ((!name.trim() && !importFile) || submitting) return
    setSubmitting(true)
    try {
      let file
      if (importFile) {
        file = await api.importSpreadsheet(importFile, modal.data?.parent_id || null)
      } else {
        const baseName = name.trim().replace(/\.xlsx$/i, '')
        file = await api.createFile({
          parent_id: modal.data?.parent_id || null,
          name: `${baseName}.xlsx`,
          type: 'file',
          content: createSpreadsheetJson(baseName),
        })
      }
      await loadTree()
      await openFile(file.id)
      hideModal()
      toast(importFile ? `Classeur « ${file.name} » importé` : `Classeur « ${file.name} » créé`, 'success', 'drop')
    } catch (err) {
      toast(err.message, 'error')
      setSubmitting(false)
    }
  }

  return (
    <div className="modal spreadsheet-create-modal">
      <div className="modal-header">
        <h3>Nouveau tableur Excel</h3>
        <button className="icon-btn" onClick={hideModal}><Icon name="close" size={15} /></button>
      </div>
      <form onSubmit={handleSubmit} className="modal-body">
        <input
          ref={inputRef}
          autoFocus={shouldAutoFocus()}
          type="text"
          placeholder="Nom du classeur"
          value={name}
          onChange={event => setName(event.target.value)}
          className="modal-input"
          disabled={Boolean(importFile)}
        />
        <div className="spreadsheet-import-divider"><span>ou</span></div>
        <label className="spreadsheet-import-picker">
          <Icon name="upload" size={18} />
          <span>{importFile ? importFile.name : 'Importer un classeur .xlsx existant'}</span>
          <input
            type="file"
            accept=".xlsx,application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
            onChange={event => setImportFile(event.target.files?.[0] || null)}
          />
        </label>
        {importFile && <button type="button" className="btn-ghost" onClick={() => setImportFile(null)}>Retirer le fichier</button>}
        <p className="modal-hint">Le tableur prend en charge plusieurs feuilles, les formules, la mise en forme, l’historique et le partage cloud.</p>
        <div className="modal-actions">
          <button type="submit" className="btn-primary" disabled={(!name.trim() && !importFile) || submitting}>
            {submitting ? 'Préparation…' : importFile ? 'Importer' : 'Créer'}
          </button>
          <button type="button" className="btn-ghost" onClick={hideModal}>Annuler</button>
        </div>
      </form>
    </div>
  )
}

function NewDefinitionsModal({ modal, hideModal }) {
  const { loadTree, openFile, toast } = useApp()
  const [name, setName] = useState('')
  const [submitting, setSubmitting] = useState(false)
  const inputRef = useModalFocus()

  const handleSubmit = async (e) => {
    e.preventDefault()
    if (!name.trim() || submitting) return
    setSubmitting(true)
    const baseName = name.trim()
    const fileName = baseName.endsWith('.json') ? baseName : `${baseName}.json`
    const title = baseName.replace(/\.json$/i, '')
    try {
      const f = await api.createFile({
        parent_id: modal.data?.parent_id || null,
        name: fileName,
        type: 'file',
        content: createDefinitionsJson(title),
      })
      await loadTree()
      await openFile(f.id)
      hideModal()
      toast(`Définitions « ${fileName} » créées`, 'success', 'drop')
    } catch (err) {
      toast(err.message, 'error')
      setSubmitting(false)
    }
  }

  return (
    <div className="modal">
      <div className="modal-header">
        <h3>Nouvelles définitions</h3>
        <button className="icon-btn" onClick={hideModal}>x</button>
      </div>
      <form onSubmit={handleSubmit} className="modal-body">
        <input
          ref={inputRef}
          autoFocus={shouldAutoFocus()}
          type="text"
          placeholder="Nom de la fiche"
          value={name}
          onChange={e => setName(e.target.value)}
          className="modal-input"
        />
        <p className="modal-hint">Crée une fiche de mots et définitions, compatible avec la révision.</p>
        <div className="modal-actions">
          <button type="submit" className="btn-primary" disabled={!name.trim() || submitting}>
            {submitting ? 'Création…' : 'Créer'}
          </button>
          <button type="button" className="btn-ghost" onClick={hideModal}>Annuler</button>
        </div>
      </form>
    </div>
  )
}

function NewQuestionnaireModal({ modal, hideModal }) {
  const { loadTree, openFile, toast } = useApp()
  const [name, setName] = useState('')
  const [submitting, setSubmitting] = useState(false)
  const inputRef = useModalFocus()

  const handleSubmit = async (e) => {
    e.preventDefault()
    if (!name.trim() || submitting) return
    setSubmitting(true)
    const baseName = name.trim()
    const fileName = baseName.endsWith('.json') ? baseName : `${baseName}.json`
    const title = baseName.replace(/\.json$/i, '')
    try {
      const f = await api.createFile({
        parent_id: modal.data?.parent_id || null,
        name: fileName,
        type: 'file',
        content: createQuestionnaireJson(title),
      })
      await loadTree()
      await openFile(f.id)
      hideModal()
      toast(`Questionnaire "${fileName}" créé`, 'success', 'drop')
    } catch (err) {
      toast(err.message, 'error')
      setSubmitting(false)
    }
  }

  return (
    <div className="modal">
      <div className="modal-header">
        <h3>Nouveau questionnaire</h3>
        <button className="icon-btn" onClick={hideModal}>x</button>
      </div>
      <form onSubmit={handleSubmit} className="modal-body">
        <input
          ref={inputRef}
          autoFocus={shouldAutoFocus()}
          type="text"
          placeholder="Nom du questionnaire"
          value={name}
          onChange={e => setName(e.target.value)}
          className="modal-input"
        />
        <p className="modal-hint">Crée un fichier JSON de questions, compatible révision random.</p>
        <div className="modal-actions">
          <button type="submit" className="btn-primary" disabled={!name.trim() || submitting}>
            {submitting ? 'Création…' : 'Créer'}
          </button>
          <button type="button" className="btn-ghost" onClick={hideModal}>Annuler</button>
        </div>
      </form>
    </div>
  )
}

function NewGraphModal({ modal, hideModal }) {
  const { loadTree, openFile, toast } = useApp()
  const [name, setName] = useState('')
  const [submitting, setSubmitting] = useState(false)
  const inputRef = useModalFocus()

  const handleSubmit = async (e) => {
    e.preventDefault()
    if (!name.trim() || submitting) return
    setSubmitting(true)
    const baseName = name.trim()
    const fileName = baseName.endsWith('.md') ? baseName : `${baseName}.md`
    const title = baseName.replace(/\.md$/i, '')
    try {
      const f = await api.createFile({
        parent_id: modal.data?.parent_id || null,
        name: fileName,
        type: 'file',
        content: createGraphMarkdown(title),
      })
      await loadTree()
      await openFile(f.id)
      hideModal()
      toast(`Graphe "${fileName}" créé`, 'success', 'drop')
    } catch (err) {
      toast(err.message, 'error')
      setSubmitting(false)
    }
  }

  return (
    <div className="modal">
      <div className="modal-header">
        <h3>Nouveau graphe</h3>
        <button className="icon-btn" onClick={hideModal}>x</button>
      </div>
      <form onSubmit={handleSubmit} className="modal-body">
        <input
          ref={inputRef}
          autoFocus={shouldAutoFocus()}
          type="text"
          placeholder="Nom du graphe"
          value={name}
          onChange={e => setName(e.target.value)}
          className="modal-input"
        />
        <p className="modal-hint">Crée une carte visuelle pour organiser idées, objectifs, questions et ressources.</p>
        <div className="modal-actions">
          <button type="submit" className="btn-primary" disabled={!name.trim() || submitting}>
            {submitting ? 'Création…' : 'Créer'}
          </button>
          <button type="button" className="btn-ghost" onClick={hideModal}>Annuler</button>
        </div>
      </form>
    </div>
  )
}

function NewFileModal({ modal, hideModal }) {
  const { loadTree, openFile, toast } = useApp()
  const [name, setName] = useState('')
  const [submitting, setSubmitting] = useState(false)
  const inputRef = useModalFocus()

  const handleSubmit = async (e) => {
    e.preventDefault()
    if (!name.trim() || submitting) return
    setSubmitting(true)
    const fileName = name.trim().endsWith('.md') ? name.trim() : name.trim() + '.md'
    try {
      const f = await api.createFile({
        parent_id: modal.data?.parent_id || null,
        name: fileName,
        type: 'file',
        content: `---\ntitle: ${name.trim()}\ntags: []\ncreated: ${new Date().toISOString()}\n---\n\n`
      })
      await loadTree()
      await openFile(f.id, { editorMode: 'split' })
      hideModal()
      toast(`"${fileName}" créé`, 'success', 'drop')
    } catch (err) {
      toast(err.message, 'error')
      setSubmitting(false)
    }
  }

  return (
    <div className="modal">
      <div className="modal-header">
        <h3>Nouveau fichier</h3>
        <button className="icon-btn" onClick={hideModal} aria-label="Fermer"><Icon name="close" size={16} /></button>
      </div>
      <form onSubmit={handleSubmit} className="modal-body">
        <input
          ref={inputRef}
          autoFocus={shouldAutoFocus()}
          type="text"
          placeholder="Nom du fichier"
          value={name}
          onChange={e => setName(e.target.value)}
          className="modal-input"
        />
        {modal.data?.parent_id && (
          <p className="modal-hint">Sera créé dans le dossier sélectionné</p>
        )}
        <div className="modal-actions">
          <button type="submit" className="btn-primary" disabled={!name.trim() || submitting}>
            {submitting ? 'Création…' : 'Créer'}
          </button>
          <button type="button" className="btn-ghost" onClick={hideModal}>Annuler</button>
        </div>
      </form>
    </div>
  )
}

function NewFolderModal({ modal, hideModal }) {
  const { loadTree, toast } = useApp()
  const [name, setName] = useState('')
  const [submitting, setSubmitting] = useState(false)
  const inputRef = useModalFocus()

  const handleSubmit = async (e) => {
    e.preventDefault()
    if (!name.trim() || submitting) return
    setSubmitting(true)
    try {
      await api.createFile({
        parent_id: modal.data?.parent_id || null,
        name: name.trim(),
        type: 'folder'
      })
      await loadTree()
      hideModal()
      toast(`Dossier "${name.trim()}" créé`, 'success', 'drop')
    } catch (err) {
      toast(err.message, 'error')
      setSubmitting(false)
    }
  }

  return (
    <div className="modal">
      <div className="modal-header">
        <h3>Nouveau dossier</h3>
        <button className="icon-btn" onClick={hideModal} aria-label="Fermer"><Icon name="close" size={16} /></button>
      </div>
      <form onSubmit={handleSubmit} className="modal-body">
        <input
          ref={inputRef}
          autoFocus={shouldAutoFocus()}
          type="text"
          placeholder="Nom du dossier"
          value={name}
          onChange={e => setName(e.target.value)}
          className="modal-input"
        />
        <div className="modal-actions">
          <button type="submit" className="btn-primary" disabled={!name.trim() || submitting}>
            {submitting ? 'Création…' : 'Créer'}
          </button>
          <button type="button" className="btn-ghost" onClick={hideModal}>Annuler</button>
        </div>
      </form>
    </div>
  )
}

function LockFolderModal({ modal, hideModal }) {
  const { loadTree, toast } = useApp()
  const [password, setPassword] = useState('')
  const [confirm, setConfirm] = useState('')
  const [submitting, setSubmitting] = useState(false)
  const inputRef = useModalFocus()

  const handleSubmit = async (e) => {
    e.preventDefault()
    if (submitting) return
    if (password !== confirm) { toast('Les mots de passe ne correspondent pas', 'error'); return }
    if (password.length < 12) { toast('Minimum 12 caractères', 'error'); return }
    setSubmitting(true)
    try {
      await api.enableFolderEncryption(modal.data.id, password)
      await loadTree()
      hideModal()
      toast('Chiffrement activé : le dossier reste ouvert dans cette session', 'success', 'lock')
    } catch (err) {
      toast(err.message, 'error')
      setSubmitting(false)
    }
  }

  return (
    <div className="modal">
      <div className="modal-header">
        <h3><Icon name="shield" size={18} /> Chiffrer le dossier</h3>
        <button className="icon-btn" onClick={hideModal} aria-label="Fermer"><Icon name="close" size={16} /></button>
      </div>
      <form onSubmit={handleSubmit} className="modal-body">
        <p className="modal-hint">
          Tout le sous-arbre sera chiffré dans SQLite. Le dossier restera ouvert dans cette session et pourra être verrouillé séparément.
        </p>
        <p className="share-security-note">Il n’existe aucune récupération : perdre le mot de passe du coffre rend ces données définitivement illisibles.</p>
        <input
          ref={inputRef}
          autoFocus={shouldAutoFocus()}
          type="password"
          placeholder="Mot de passe"
          value={password}
          onChange={e => setPassword(e.target.value)}
          className="modal-input"
        />
        <input
          type="password"
          placeholder="Confirmer le mot de passe"
          value={confirm}
          onChange={e => setConfirm(e.target.value)}
          className="modal-input"
        />
        <div className="modal-actions">
          <button type="submit" className="btn-danger" disabled={!password || !confirm || submitting}>
            {submitting ? 'Chiffrement…' : 'Activer le chiffrement'}
          </button>
          <button type="button" className="btn-ghost" onClick={hideModal}>Annuler</button>
        </div>
      </form>
    </div>
  )
}

function DisableEncryptionModal({ modal, hideModal }) {
  const { loadTree, toast } = useApp()
  const [password, setPassword] = useState('')
  const [submitting, setSubmitting] = useState(false)
  const inputRef = useModalFocus()

  const handleSubmit = async (event) => {
    event.preventDefault()
    if (!password || submitting) return
    setSubmitting(true)
    try {
      await api.disableFolderEncryption(modal.data.id, password)
      await loadTree()
      hideModal()
      toast('Chiffrement désactivé : le sous-arbre est désormais stocké en clair', 'success')
    } catch (error) {
      toast(error.message, 'error')
      setSubmitting(false)
    }
  }

  return (
    <div className="modal">
      <div className="modal-header">
        <h3>Désactiver le chiffrement</h3>
        <button className="icon-btn" onClick={hideModal} aria-label="Fermer"><Icon name="close" size={16} /></button>
      </div>
      <form onSubmit={handleSubmit} className="modal-body">
        <p className="modal-hint">
          Cette opération réécrira toutes les notes du dossier en clair dans SQLite. Le verrouillage seul ne protégera plus une fuite de base.
        </p>
        <input
          ref={inputRef}
          autoFocus={shouldAutoFocus()}
          type="password"
          placeholder="Mot de passe du coffre"
          value={password}
          onChange={event => setPassword(event.target.value)}
          className="modal-input"
          autoComplete="current-password"
        />
        <div className="modal-actions">
          <button type="submit" className="btn-danger" disabled={!password || submitting}>
            {submitting ? 'Déchiffrement…' : 'Stocker en clair'}
          </button>
          <button type="button" className="btn-ghost" onClick={hideModal}>Annuler</button>
        </div>
      </form>
    </div>
  )
}

function ExportVaultModal({ hideModal }) {
  const { toast } = useApp()
  const [password, setPassword] = useState('')
  const [submitting, setSubmitting] = useState(false)
  const inputRef = useModalFocus()

  const handleSubmit = async (event) => {
    event.preventDefault()
    if (submitting) return
    setSubmitting(true)
    try {
      await api.exportObsidian(password)
      hideModal()
      toast('Export ZIP préparé')
    } catch (error) {
      toast(error.message, 'error')
      setSubmitting(false)
    }
  }

  return (
    <div className="modal">
      <div className="modal-header">
        <h3>Exporter vers Obsidian</h3>
        <button className="icon-btn" onClick={hideModal} aria-label="Fermer"><Icon name="close" size={16} /></button>
      </div>
      <form onSubmit={handleSubmit} className="modal-body">
        <p className="modal-hint">
          Si ton coffre contient des dossiers chiffrés, saisis son mot de passe. Les notes seront déchiffrées uniquement pour produire le ZIP.
        </p>
        <p className="share-security-note">
          Attention : le ZIP Obsidian obtenu contient les notes en clair. Conserve-le dans un emplacement protégé.
        </p>
        <input
          ref={inputRef}
          autoFocus={shouldAutoFocus()}
          type="password"
          placeholder="Mot de passe du coffre (si nécessaire)"
          value={password}
          onChange={event => setPassword(event.target.value)}
          className="modal-input"
          autoComplete="current-password"
        />
        <div className="modal-actions">
          <button type="submit" className="btn-primary" disabled={submitting}>
            {submitting ? 'Préparation…' : 'Télécharger le ZIP'}
          </button>
          <button type="button" className="btn-ghost" onClick={hideModal}>Annuler</button>
        </div>
      </form>
    </div>
  )
}

function AccountModal({ hideModal }) {
  const { currentUser, logout, toast } = useApp()
  const [currentPassword, setCurrentPassword] = useState('')
  const [newPassword, setNewPassword] = useState('')
  const [confirm, setConfirm] = useState('')
  const [submitting, setSubmitting] = useState(false)
  const [vaultCurrent, setVaultCurrent] = useState('')
  const [vaultNew, setVaultNew] = useState('')
  const [vaultConfirm, setVaultConfirm] = useState('')
  const [vaultSubmitting, setVaultSubmitting] = useState(false)
  const inputRef = useModalFocus()

  const handleChangePassword = async (e) => {
    e.preventDefault()
    if (submitting) return
    if (newPassword !== confirm) { toast('Les mots de passe ne correspondent pas', 'error'); return }
    if (newPassword.length < 10) { toast('Minimum 10 caractères', 'error'); return }
    setSubmitting(true)
    try {
      await api.authChangePassword(currentPassword, newPassword)
      toast('Mot de passe modifié')
      setCurrentPassword('')
      setNewPassword('')
      setConfirm('')
    } catch (err) {
      toast(err.message, 'error')
    } finally {
      setSubmitting(false)
    }
  }

  const handleLogout = async () => {
    hideModal()
    await logout()
  }

  const handleVaultPassword = async (event) => {
    event.preventDefault()
    if (vaultSubmitting) return
    if (vaultNew !== vaultConfirm) { toast('Les mots de passe du coffre ne correspondent pas', 'error'); return }
    if (vaultNew.length < 12) { toast('Le mot de passe du coffre doit contenir au moins 12 caractères', 'error'); return }
    setVaultSubmitting(true)
    try {
      await api.changeVaultPassword(vaultCurrent, vaultNew)
      setVaultCurrent('')
      setVaultNew('')
      setVaultConfirm('')
      toast('Mot de passe du coffre modifié; tous les dossiers chiffrés ont été verrouillés')
    } catch (error) {
      toast(error.message, 'error')
    } finally {
      setVaultSubmitting(false)
    }
  }

  return (
    <div className="modal">
      <div className="modal-header">
        <h3>Compte</h3>
        <button className="icon-btn" onClick={hideModal} aria-label="Fermer"><Icon name="close" size={16} /></button>
      </div>
      <div className="modal-body">
        <p className="modal-hint">Connecté en tant que <strong>{currentUser?.username}</strong></p>
        <form onSubmit={handleChangePassword} className="modal-body" style={{ padding: 0 }}>
          <input
            ref={inputRef}
            autoFocus={shouldAutoFocus()}
            type="password"
            placeholder="Mot de passe actuel"
            value={currentPassword}
            onChange={e => setCurrentPassword(e.target.value)}
            className="modal-input"
            autoComplete="current-password"
          />
          <input
            type="password"
            placeholder="Nouveau mot de passe (min. 10 caractères)"
            value={newPassword}
            onChange={e => setNewPassword(e.target.value)}
            className="modal-input"
            autoComplete="new-password"
          />
          <input
            type="password"
            placeholder="Confirmer le nouveau mot de passe"
            value={confirm}
            onChange={e => setConfirm(e.target.value)}
            className="modal-input"
            autoComplete="new-password"
          />
          <div className="modal-actions">
            <button type="submit" className="btn-primary" disabled={!currentPassword || !newPassword || !confirm || submitting}>
              {submitting ? 'Modification…' : 'Changer le mot de passe'}
            </button>
          </div>
        </form>
        <hr className="modal-divider" />
        <form onSubmit={handleVaultPassword} className="modal-body" style={{ padding: 0 }}>
          <h4>Mot de passe du coffre chiffré</h4>
          <p className="modal-hint">Ce mot de passe est indépendant de la connexion et ouvre les dossiers chiffrés.</p>
          <input
            type="password"
            placeholder="Mot de passe actuel du coffre"
            value={vaultCurrent}
            onChange={event => setVaultCurrent(event.target.value)}
            className="modal-input"
            autoComplete="current-password"
          />
          <input
            type="password"
            placeholder="Nouveau mot de passe du coffre (12 caractères minimum)"
            value={vaultNew}
            onChange={event => setVaultNew(event.target.value)}
            className="modal-input"
            autoComplete="new-password"
          />
          <input
            type="password"
            placeholder="Confirmer le mot de passe du coffre"
            value={vaultConfirm}
            onChange={event => setVaultConfirm(event.target.value)}
            className="modal-input"
            autoComplete="new-password"
          />
          <div className="modal-actions">
            <button type="submit" className="btn-primary" disabled={!vaultCurrent || !vaultNew || !vaultConfirm || vaultSubmitting}>
              {vaultSubmitting ? 'Modification…' : 'Changer le mot de passe du coffre'}
            </button>
          </div>
        </form>
        <div className="modal-actions">
          <button type="button" className="btn-danger" onClick={handleLogout}>Se déconnecter</button>
        </div>
      </div>
    </div>
  )
}
