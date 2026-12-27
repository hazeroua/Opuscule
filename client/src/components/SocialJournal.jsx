import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { marked } from 'marked'
import { useApp } from '../context/useApp'
import { sanitizeHtml } from '../utils/sanitizeHtml'
import { useArticleReadTracker } from '../utils/useArticleReadTracker'
import { promptImageUrl } from '../utils/imageInput'
import Icon from './Icons'
import MarkdownHtml from './MarkdownHtml'
import * as api from '../api'

marked.setOptions({ breaks: true, gfm: true })

const EMPTY_FORM = {
  title: '',
  excerpt: '',
  content: '',
  status: 'published',
  published_on: localDate(),
  tags: '',
  event_id: '',
  cover_image_data: '',
}

export default function SocialJournal() {
  const { toast, articleReadingFocus, dispatch } = useApp()
  const [scope, setScope] = useState('feed')
  const [query, setQuery] = useState('')
  const [articles, setArticles] = useState([])
  const [events, setEvents] = useState([])
  const [selected, setSelected] = useState(null)
  const [loading, setLoading] = useState(true)
  // Écran plein affiché : 'feed' (le magazine), 'article' (page dédiée d'un
  // texte) ou 'write' (composition/édition). Un seul écran visible à la
  // fois, sur tous les gabarits — cliquer un article change de page, il ne
  // s'ouvre plus dans un volet à côté du fil.
  const [screen, setScreen] = useState('feed')
  const [editingId, setEditingId] = useState(null)
  const [form, setForm] = useState(EMPTY_FORM)
  const [comment, setComment] = useState('')
  const [replyTo, setReplyTo] = useState(null)
  const [replyBody, setReplyBody] = useState('')

  const backToFeed = useCallback(() => setScreen('feed'), [])

  useEffect(() => () => dispatch({ type: 'SET_ARTICLE_READING_FOCUS', payload: false }), [dispatch])

  const toggleReadingFocus = useCallback(() => {
    dispatch({ type: 'SET_ARTICLE_READING_FOCUS', payload: !articleReadingFocus })
  }, [articleReadingFocus, dispatch])

  const loadArticles = useCallback(async () => {
    setLoading(true)
    try {
      const rows = await api.getArticles({ scope, q: query, date: localDate() })
      setArticles(rows)
    } catch (err) {
      toast(err.message || 'Journal impossible a charger', 'error')
    } finally {
      setLoading(false)
    }
  }, [query, scope, toast])

  useEffect(() => { loadArticles() }, [loadArticles])

  useEffect(() => {
    let cancelled = false
    api.getHistoricalEvents()
      .then(rows => { if (!cancelled) setEvents(rows) })
      .catch(() => { if (!cancelled) setEvents([]) })
    return () => { cancelled = true }
  }, [])

  useEffect(() => {
    const pendingArticleId = window.sessionStorage.getItem('pw-open-article')
    if (pendingArticleId) {
      window.sessionStorage.removeItem('pw-open-article')
      openArticle(pendingArticleId)
    }

    const handler = async (event) => {
      const id = event.detail?.articleId
      if (!id) return
      await openArticle(id)
    }
    window.addEventListener('philoweek:open-article', handler)
    return () => window.removeEventListener('philoweek:open-article', handler)
  }, [])

  const readerRef = useRef(null)
  const markedReadRef = useRef(new Set())

  // On ne compte pas l'auteur comme lecteur de son propre article.
  const trackable = screen === 'article' && !!selected && !selected.can_edit

  const applyReadSummary = useCallback((id, summary) => {
    const patch = current => (current?.id === id ? { ...current, ...summary } : current)
    setSelected(patch)
    setArticles(rows => rows.map(row => (row.id === id ? { ...row, ...summary } : row)))
  }, [])

  const markSelectedRead = useCallback(async () => {
    if (!selected) return
    const id = selected.id
    if (markedReadRef.current.has(id)) return
    markedReadRef.current.add(id)
    try {
      const summary = await api.markArticleRead(id)
      applyReadSummary(id, summary)
    } catch (_) {
      markedReadRef.current.delete(id)
    }
  }, [selected, applyReadSummary])

  useArticleReadTracker({
    articleId: selected?.id,
    enabled: trackable,
    alreadyRead: Boolean(selected?.read_by_me),
    scrollElRef: readerRef,
    onRead: markSelectedRead,
  })

  const openArticle = async (id) => {
    try {
      const full = await api.getArticle(id)
      setSelected(full)
      setScreen('article')
    } catch (err) {
      toast(err.message || 'Article introuvable', 'error')
    }
  }

  const startCreate = () => {
    setEditingId(null)
    setForm({ ...EMPTY_FORM, published_on: localDate() })
    setScreen('write')
  }

  const startEdit = (article) => {
    setEditingId(article.id)
    setForm({
      title: article.title || '',
      excerpt: article.excerpt || '',
      content: article.content || '',
      status: article.status || 'draft',
      published_on: article.published_on || localDate(),
      tags: parseTags(article.tags).join(', '),
      event_id: article.event_id || '',
      cover_image_data: article.cover_image_data || '',
    })
    setScreen('write')
  }

  const saveArticle = async (event) => {
    event.preventDefault()
    const payload = {
      ...form,
      tags: form.tags.split(',').map(tag => tag.trim()).filter(Boolean),
      event_id: form.event_id || null,
    }
    try {
      const saved = editingId
        ? await api.updateArticle(editingId, payload)
        : await api.createArticle(payload)
      toast(saved.status === 'published' ? 'Article publié' : 'Brouillon enregistré', 'success', saved.status === 'published' ? 'finish' : 'drop')
      await loadArticles()
      await openArticle(saved.id)
    } catch (err) {
      toast(err.message || 'Article impossible à enregistrer', 'error')
    }
  }

  const removeArticle = async (article) => {
    if (!window.confirm(`Supprimer "${article.title}" ?`)) return
    try {
      await api.deleteArticle(article.id)
      setSelected(null)
      setScreen('feed')
      await loadArticles()
      toast('Article supprimé', 'success', 'remove')
    } catch (err) {
      toast(err.message || 'Suppression impossible', 'error')
    }
  }

  const copyPublicLink = async (article) => {
    const url = `${window.location.origin}/articles/${encodeURIComponent(article.id)}`
    try {
      await navigator.clipboard.writeText(url)
      toast('Lien public copié')
    } catch (_) {
      window.prompt('Lien public de l article', url)
    }
  }

  const toggleLike = async (article) => {
    try {
      const summary = await api.toggleArticleReaction(article.id)
      const patch = current => current?.id === article.id ? { ...current, ...summary } : current
      setSelected(patch)
      setArticles(rows => rows.map(row => row.id === article.id ? { ...row, ...summary } : row))
    } catch (err) {
      toast(err.message || 'Reaction impossible', 'error')
    }
  }

  const publishComment = async (body, parentId = null) => {
    if (!selected || !body.trim()) return false
    try {
      const saved = await api.createArticleComment(selected.id, body, parentId)
      setSelected(current => ({
        ...current,
        comments: [...(current.comments || []), saved],
        comment_count: Number(current.comment_count || 0) + 1,
      }))
      return true
    } catch (err) {
      toast(err.message || 'Commentaire impossible', 'error')
      return false
    }
  }

  const sendComment = async (event) => {
    event.preventDefault()
    if (await publishComment(comment)) setComment('')
  }

  const sendReply = async (event) => {
    event.preventDefault()
    if (!replyTo) return
    if (await publishComment(replyBody, replyTo.id)) {
      setReplyBody('')
      setReplyTo(null)
    }
  }

  const removeComment = async (commentId) => {
    try {
      const result = await api.deleteArticleComment(commentId)
      setSelected(current => ({
        ...current,
        comments: (current.comments || []).filter(item => !(result.deleted_ids || [commentId]).includes(item.id)),
        comment_count: Math.max(0, Number(current.comment_count || 0) - (result.deleted_ids || [commentId]).length),
      }))
      if ((result.deleted_ids || [commentId]).includes(replyTo?.id)) setReplyTo(null)
    } catch (err) {
      toast(err.message || 'Suppression impossible', 'error')
    }
  }

  const handleCover = async (file) => {
    if (!file) return
    try {
      const dataUrl = await fileToWebpDataUrl(file)
      setForm(current => ({ ...current, cover_image_data: dataUrl }))
    } catch (_) {
      toast('Image impossible a lire', 'error')
    }
  }

  const handleCoverUrl = () => {
    try {
      const url = promptImageUrl()
      if (url) setForm(current => ({ ...current, cover_image_data: url }))
    } catch (err) {
      toast(err.message || 'URL invalide', 'error')
    }
  }

  const featured = articles[0]
  const rest = articles.slice(1)

  return (
    <div className={`social-journal-page ${articleReadingFocus ? 'reading-focus' : ''}`} data-screen={screen}>
      {(screen === 'article' || screen === 'write') && (
        <button type="button" className="magazine-back" onClick={backToFeed}>
          <Icon name="back" size={16} /> Retour au magazine
        </button>
      )}

      {screen === 'feed' && (
        <>
          <header className="magazine-masthead">
            <div>
              <span>Journal public</span>
              <h1>Le Magazine</h1>
              <p>
                {loading
                  ? 'Chargement des derniers textes...'
                  : articles.length
                    ? `${articles.length} article${articles.length > 1 ? 's' : ''} publié${articles.length > 1 ? 's' : ''} par la communauté`
                    : 'Les textes publiés par les membres du réseau'}
              </p>
            </div>
            <button type="button" className="btn-primary" onClick={startCreate}>
              <Icon name="edit" size={16} /> Écrire
            </button>
          </header>

          <section className="magazine-toolbar">
            <div className="social-tabs">
              {[
                ['feed', 'Fil'],
                ['mine', 'Mes articles'],
              ].map(([key, label]) => (
                <button key={key} type="button" className={scope === key ? 'active' : ''} onClick={() => setScope(key)}>
                  {label}
                </button>
              ))}
            </div>
            <input value={query} onChange={event => setQuery(event.target.value)} placeholder="Rechercher un article, un auteur..." />
          </section>

          <div className="magazine-body">
            {loading && (
              <div className="magazine-skeleton">
                <div className="magazine-skeleton-hero" />
                <div className="magazine-skeleton-grid">
                  <div /><div /><div />
                </div>
              </div>
            )}
            {!loading && articles.length === 0 && (
              <div className="magazine-empty">
                <Icon name="newspaper" size={40} />
                <h2>{scope === 'mine' ? "Tu n'as pas encore publié" : 'Aucun article pour le moment'}</h2>
                <p>{scope === 'mine' ? "Partage ta première réflexion avec le réseau." : 'Sois le premier à publier un texte dans le journal public.'}</p>
                <button type="button" className="btn-primary" onClick={startCreate}>Écrire un article</button>
              </div>
            )}
            {!loading && featured && (
              <>
                <FeaturedCard article={featured} onOpen={openArticle} />
                {rest.length > 0 && (
                  <div className="magazine-grid">
                    {rest.map(article => (
                      <GridCard key={article.id} article={article} onOpen={openArticle} />
                    ))}
                  </div>
                )}
              </>
            )}
          </div>
        </>
      )}

      {screen === 'write' && (
        <ArticleForm
          form={form}
          setForm={setForm}
          events={events}
          editingId={editingId}
          onSubmit={saveArticle}
          onCancel={backToFeed}
          onCover={handleCover}
          onCoverUrl={handleCoverUrl}
        />
      )}

      {screen === 'article' && selected && (
        <main className="article-page" ref={readerRef}>
          <ArticleView
            article={selected}
            onEdit={() => startEdit(selected)}
            onDelete={() => removeArticle(selected)}
            onCopyLink={() => copyPublicLink(selected)}
            onLike={() => toggleLike(selected)}
            comment={comment}
            setComment={setComment}
            onComment={sendComment}
            replyTo={replyTo}
            replyBody={replyBody}
            setReplyBody={setReplyBody}
            onReply={sendReply}
            onStartReply={item => { setReplyTo(item); setReplyBody('') }}
            onCancelReply={() => { setReplyTo(null); setReplyBody('') }}
            onRemoveComment={removeComment}
            readingFocus={articleReadingFocus}
            onToggleReadingFocus={toggleReadingFocus}
          />
        </main>
      )}
    </div>
  )
}

// Carte "une" du magazine : le premier article du fil, en grand format.
function FeaturedCard({ article, onOpen }) {
  const unread = !article.can_edit && !article.read_by_me
  return (
    <article className={`magazine-hero ${unread ? 'unread' : ''}`} onClick={() => onOpen(article.id)}>
      <div className="magazine-hero-media">
        {article.cover_image_data
          ? <img src={article.cover_image_data} alt="" loading="lazy" referrerPolicy="no-referrer" />
          : <Icon name="newspaper" size={44} />}
      </div>
      <div className="magazine-hero-content">
        <span className="magazine-hero-line">
          {unread && <i className="article-unread-dot" title="Non lu" />}
          {formatDate(article.published_on || article.created_at)}
          {article.status === 'draft' && <em className="magazine-draft-badge">Brouillon</em>}
        </span>
        <h2>{article.title}</h2>
        <p>{article.excerpt || stripMarkdown(article.content).slice(0, 220)}</p>
        <div className="magazine-hero-meta">
          <span className="magazine-author">{article.author_username || 'Compte supprimé'}</span>
          <span><Icon name="eye" size={13} /> {article.read_count || 0}</span>
          <span><Icon name="heart" size={13} /> {article.like_count || 0}</span>
          <span>{article.comment_count || 0} comm.</span>
        </div>
      </div>
    </article>
  )
}

// Carte de grille : le reste du fil, en format compact et régulier.
function GridCard({ article, onOpen }) {
  const unread = !article.can_edit && !article.read_by_me
  return (
    <article className={`magazine-card ${unread ? 'unread' : ''}`} onClick={() => onOpen(article.id)}>
      <ArticleMedia src={article.cover_image_data} className="magazine-card-media" />
      <div className="magazine-card-body">
        <span className="magazine-card-line">
          {unread && <i className="article-unread-dot" title="Non lu" />}
          {formatDate(article.published_on || article.created_at)}
          {!unread && !article.can_edit && (
            <em className="article-read-flag"><Icon name="check" size={12} /> Lu</em>
          )}
        </span>
        <h3>{article.title}</h3>
        <p>{article.excerpt || stripMarkdown(article.content).slice(0, 120)}</p>
        <small>
          {article.author_username || 'Compte supprimé'} · <Icon name="eye" size={12} /> {article.read_count || 0} · {article.like_count || 0} j'aime
        </small>
        {article.status === 'draft' && <em className="magazine-draft-badge">Brouillon</em>}
      </div>
    </article>
  )
}

function ArticleView({ article, onEdit, onDelete, onCopyLink, onLike, comment, setComment, onComment, replyTo, replyBody, setReplyBody, onReply, onStartReply, onCancelReply, onRemoveComment, readingFocus, onToggleReadingFocus }) {
  const html = useMemo(() => sanitizeHtml(marked(article.content || ''), { allowRemoteImages: true }), [article.content])
  return (
    <article className="article-view">
      {article.cover_image_data && (
        <div className="article-cover-frame">
          <img className="article-cover" src={article.cover_image_data} alt="" referrerPolicy="no-referrer" />
        </div>
      )}
      <div className="article-view-head">
        <div>
          <span>{formatDate(article.published_on || article.created_at)}</span>
          <h2>{article.title}</h2>
          <p>publie par {article.author_username || 'Compte supprimé'}</p>
        </div>
        {(article.status === 'published' || article.can_edit) && (
          <div className="article-owner-actions">
            <button type="button" className="btn-ghost" onClick={onToggleReadingFocus}>
              <Icon name={readingFocus ? 'close' : 'expand'} size={16} /> {readingFocus ? 'Quitter la lecture' : 'Agrandir'}
            </button>
            {article.status === 'published' && <button type="button" className="btn-ghost" onClick={onCopyLink}>Copier le lien</button>}
            {article.can_edit && <button type="button" className="btn-ghost" onClick={onEdit}>Modifier</button>}
            {article.can_edit && <button type="button" className="btn-ghost danger" onClick={onDelete}>Supprimer</button>}
          </div>
        )}
      </div>
      {article.excerpt && <p className="article-lede">{article.excerpt}</p>}
      {article.event_title && (
        <div className="article-event-link">
          <Icon name="timeline" size={16} />
          Lie à la frise : <strong>{article.event_title}</strong>
          <span>{article.event_start_label}{article.event_end_label ? ` - ${article.event_end_label}` : ''}</span>
        </div>
      )}
      <TagLine tags={parseTags(article.tags)} />
      <MarkdownHtml className="article-markdown markdown-preview" html={html} />
      <div className="article-social-row">
        <button type="button" className={article.liked_by_me ? 'active' : ''} onClick={onLike}>
          <Icon name="heart" size={16} /> {article.like_count || 0}
        </button>
        <span><Icon name="eye" size={16} /> {article.read_count || 0} lecteur{Number(article.read_count || 0) > 1 ? 's' : ''}</span>
        <span>{article.comment_count || 0} commentaire{Number(article.comment_count || 0) > 1 ? 's' : ''}</span>
      </div>
      <section className="article-comments">
        <h3>Conversation</h3>
        <form onSubmit={onComment}>
          <input value={comment} onChange={event => setComment(event.target.value)} placeholder="Ajouter un commentaire..." />
          <button type="submit" className="btn-primary" disabled={!comment.trim()}>Publier</button>
        </form>
        <CommentThreadList
          comments={article.comments || []}
          replyTo={replyTo}
          replyBody={replyBody}
          setReplyBody={setReplyBody}
          onReply={onReply}
          onStartReply={onStartReply}
          onCancelReply={onCancelReply}
          onRemoveComment={onRemoveComment}
        />
      </section>
    </article>
  )
}

function CommentThreadList({ comments, replyTo, replyBody, setReplyBody, onReply, onStartReply, onCancelReply, onRemoveComment }) {
  const threads = buildCommentThreads(comments)
  return threads.map(comment => (
    <CommentThread
      key={comment.id}
      comment={comment}
      replyTo={replyTo}
      replyBody={replyBody}
      setReplyBody={setReplyBody}
      onReply={onReply}
      onStartReply={onStartReply}
      onCancelReply={onCancelReply}
      onRemoveComment={onRemoveComment}
    />
  ))
}

function CommentThread({ comment, replyTo, replyBody, setReplyBody, onReply, onStartReply, onCancelReply, onRemoveComment }) {
  const isReply = Boolean(comment.parent_id)
  return (
    <article className={`article-comment ${isReply ? 'article-comment-reply' : ''}`}>
      <div className="article-comment-head">
        <strong>{comment.author_username || 'Compte supprimé'}</strong>
        <span>{formatDate(comment.created_at)}</span>
      </div>
      <p>{comment.body}</p>
      <div className="article-comment-actions">
        {!isReply && <button type="button" className="article-comment-reply-button" onClick={() => onStartReply(comment)}>Répondre</button>}
        {Boolean(comment.can_edit) && <button type="button" onClick={() => onRemoveComment(comment.id)}>Supprimer</button>}
      </div>
      {replyTo?.id === comment.id && (
        <form className="article-reply-form" onSubmit={onReply}>
          <span>Réponse à {comment.author_username || 'ce commentaire'}</span>
          <input autoFocus value={replyBody} onChange={event => setReplyBody(event.target.value)} placeholder="Écrire une réponse..." />
          <div>
            <button type="button" className="btn-ghost" onClick={onCancelReply}>Annuler</button>
            <button type="submit" className="btn-primary" disabled={!replyBody.trim()}>Répondre</button>
          </div>
        </form>
      )}
      {comment.children?.map(child => (
        <CommentThread
          key={child.id}
          comment={child}
          replyTo={replyTo}
          replyBody={replyBody}
          setReplyBody={setReplyBody}
          onReply={onReply}
          onStartReply={onStartReply}
          onCancelReply={onCancelReply}
          onRemoveComment={onRemoveComment}
        />
      ))}
    </article>
  )
}

function buildCommentThreads(comments) {
  const byId = new Map((comments || []).map(comment => [comment.id, { ...comment, children: [] }]))
  const roots = []
  byId.forEach(comment => {
    const parent = comment.parent_id ? byId.get(comment.parent_id) : null
    if (parent) parent.children.push(comment)
    else roots.push(comment)
  })
  return roots
}

function ArticleForm({ form, setForm, events, editingId, onSubmit, onCancel, onCover, onCoverUrl }) {
  const preview = useMemo(() => sanitizeHtml(marked(form.content || ''), { allowRemoteImages: true }), [form.content])
  return (
    <form className="article-form" onSubmit={onSubmit}>
      <div className="article-form-head">
        <div>
          <span>{editingId ? 'Modifier' : 'Nouvel article'}</span>
          <h2>{editingId ? 'Reprendre le texte' : 'Publier dans le journal'}</h2>
        </div>
        <div>
          <button type="button" className="btn-ghost" onClick={onCancel}>Annuler</button>
          <button type="submit" className="btn-primary" disabled={!form.title.trim() || !form.content.trim()}>
            Enregistrer
          </button>
        </div>
      </div>
      <input value={form.title} onChange={event => setForm({ ...form, title: event.target.value })} placeholder="Titre de l'article" />
      <textarea value={form.excerpt} onChange={event => setForm({ ...form, excerpt: event.target.value })} placeholder="Accroche courte" />
      <div className="article-form-grid">
        <label>
          Statut
          <select value={form.status} onChange={event => setForm({ ...form, status: event.target.value })}>
            <option value="published">Publie</option>
            <option value="draft">Brouillon</option>
          </select>
        </label>
        <label>
          Date du journal
          <input type="date" value={form.published_on} onChange={event => setForm({ ...form, published_on: event.target.value })} />
        </label>
        <label>
          Carte de frise
          <select value={form.event_id} onChange={event => setForm({ ...form, event_id: event.target.value })}>
            <option value="">Aucune</option>
            {events.map(event => (
              <option key={event.id} value={event.id}>{event.start_label} · {event.title}</option>
            ))}
          </select>
        </label>
      </div>
      <input value={form.tags} onChange={event => setForm({ ...form, tags: event.target.value })} placeholder="Tags séparés par virgules" />
      <div className="article-cover-actions">
        <label className="article-cover-picker">
          <Icon name="upload" size={16} />
          Image de couverture
          <input type="file" accept="image/*" hidden onChange={event => onCover(event.target.files?.[0])} />
        </label>
        <button type="button" className="btn-ghost" onClick={onCoverUrl}>
          <Icon name="link" size={16} /> Coller un lien
        </button>
      </div>
      {form.cover_image_data && (
        <div className="article-cover-preview">
          <img src={form.cover_image_data} alt="" referrerPolicy="no-referrer" />
          <button type="button" onClick={() => setForm({ ...form, cover_image_data: '' })}>Retirer</button>
        </div>
      )}
      <div className="article-compose">
        <textarea value={form.content} onChange={event => setForm({ ...form, content: event.target.value })} placeholder="Texte en Markdown" />
        <MarkdownHtml className="article-preview markdown-preview" html={preview || '<p class="preview-empty">Aperçu</p>'} />
      </div>
    </form>
  )
}

function TagLine({ tags }) {
  if (!tags.length) return null
  return <div className="article-tags">{tags.map(tag => <span key={tag}>#{tag}</span>)}</div>
}

// Média d'un article : cadre au format constant (object-fit: cover) quand une
// image existe, sinon un placeholder neutre pour garder des cartes alignées.
function ArticleMedia({ src, className = '' }) {
  return (
    <div className={`${className} ${src ? 'has-image' : 'no-image'}`}>
      {src
        ? <img src={src} alt="" loading="lazy" referrerPolicy="no-referrer" />
        : <Icon name="newspaper" size={22} />}
    </div>
  )
}

function parseTags(value) {
  try {
    const parsed = JSON.parse(String(value || '[]'))
    return Array.isArray(parsed) ? parsed.map(String) : []
  } catch (_) {
    return []
  }
}

function stripMarkdown(value) {
  return String(value || '')
    .replace(/[#*_`>\[\]()!-]/g, ' ')
    .replace(/\s+/g, ' ')
    .trim()
}

function localDate() {
  const date = new Date()
  const offset = date.getTimezoneOffset() * 60000
  return new Date(date.getTime() - offset).toISOString().slice(0, 10)
}

function formatDate(value) {
  if (!value) return ''
  const date = new Date(String(value).length === 10 ? `${value}T12:00:00` : value)
  if (!Number.isFinite(date.getTime())) return String(value)
  return date.toLocaleDateString('fr-FR', { day: '2-digit', month: 'short', year: 'numeric' })
}

async function fileToWebpDataUrl(file) {
  const bitmap = await createImageBitmap(file)
  const canvas = document.createElement('canvas')
  const max = 1400
  const ratio = Math.min(1, max / Math.max(bitmap.width, bitmap.height))
  canvas.width = Math.round(bitmap.width * ratio)
  canvas.height = Math.round(bitmap.height * ratio)
  canvas.getContext('2d').drawImage(bitmap, 0, 0, canvas.width, canvas.height)
  return canvas.toDataURL('image/webp', 0.82)
}
