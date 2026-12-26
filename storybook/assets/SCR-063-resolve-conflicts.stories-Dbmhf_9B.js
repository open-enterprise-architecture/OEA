import{n as e}from"./rolldown-runtime-Dxh6kD9_.js";import{mt as t,pt as n}from"./iframe-IAW_vufi.js";import{n as r,t as i}from"./Modal-BG-0JKRV.js";import{a,r as o}from"./session-BRpFctLd.js";import{n as s,t as c}from"./AppHeader-s9SOQoqW.js";import{h as l,i as u,m as d,p as f,s as p,u as m,v as h}from"./solutions-Cn92Bx7e.js";import{n as g,t as _}from"./SolutionPage-BwbGHhve.js";import{n as v,t as y}from"./DeltaMergeDialog-CBHqAICM.js";var b,x,S,C,w,T,E,D,O,k,A;function j(){return(j=e((()=>{n(),r(),s(),v(),g(),o(),l(),t(),{expect:b,userEvent:x,within:S}=__STORYBOOK_MODULE_TEST__,C=[d(m.id),d(m.id,{field:`fd000000-0000-4000-8000-000000000001`,label:`Owner`,dataType:`string`,before:`IT`,current:`Finance`,after:`Sales`})],w={title:`Screens/SCR-063 Resolve conflicts`,component:y},T={render:()=>({components:{AppHeader:c,DeltaMergeDialog:y,UModal:i},setup:()=>(a.me=p,a.loaded=!0,{fetchFn:h({me:p,deltas:[...u,m],goLiveConflicts:C}).fetch,id:f[0].id,conflicts:C}),template:`
      <AppHeader :fetch-fn="fetchFn" />
      <UModal :open="true" title="Resolve conflicts">
        <template #body>
          <DeltaMergeDialog :solution-id="id" :conflicts="conflicts" :fetch-fn="fetchFn" />
        </template>
      </UModal>`}),play:async({canvasElement:e})=>{let t=S(e.ownerDocument.body);await b(await t.findByText(`Keep the current value: 15`)).toBeInTheDocument(),await b(t.getByRole(`button`,{name:`Apply`})).toBeDisabled()}},E={render:()=>({components:{AppHeader:c,SolutionPage:_},setup:()=>(a.me=p,a.loaded=!0,{fetchFn:h({me:p,deltas:[...u,m],goLiveConflicts:C}).fetch,id:f[0].id}),template:`
      <AppHeader :fetch-fn="fetchFn" />
      <SolutionPage :id="id" :fetch-fn="fetchFn" />`}),play:async({canvasElement:e})=>{let t=S(e),n=S(e.ownerDocument.body);await x.click(await t.findByRole(`button`,{name:`Go live`})),await b(await n.findByText(`Resolve conflicts`)).toBeInTheDocument(),await b(n.getByRole(`button`,{name:`Apply`})).toBeDisabled()}},D=d(m.id,{kind:`not-in-metamodel`,field:`fd000000-0000-4000-8000-000000000007`,label:`Cost Center`,dataType:`string`,before:null,current:null,after:`CC-100`}),O={render:()=>({components:{AppHeader:c,DeltaMergeDialog:y,UModal:i},setup:()=>(a.me=p,a.loaded=!0,{fetchFn:h({me:p,deltas:[...u,m],goLiveConflicts:[D]}).fetch,id:f[0].id,conflicts:[D]}),template:`
      <AppHeader :fetch-fn="fetchFn" />
      <UModal :open="true" title="Resolve conflicts">
        <template #body>
          <DeltaMergeDialog :solution-id="id" :conflicts="conflicts" :fetch-fn="fetchFn" />
        </template>
      </UModal>`}),play:async({canvasElement:e})=>{let t=S(e.ownerDocument.body);await b(await t.findByText(`Resolve later as an open issue`)).toBeInTheDocument(),await b(t.getByRole(`button`,{name:`Apply`})).toBeEnabled()}},k={render:()=>({components:{AppHeader:c,DeltaMergeDialog:y,UModal:i},setup:()=>(a.me=p,a.loaded=!0,{fetchFn:h({me:p,deltas:[...u,structuredClone(m)],goLiveConflicts:C,staleOnce:!0}).fetch,id:f[0].id,conflicts:C}),template:`
      <AppHeader :fetch-fn="fetchFn" />
      <UModal :open="true" title="Resolve conflicts">
        <template #body>
          <DeltaMergeDialog :solution-id="id" :conflicts="conflicts" :fetch-fn="fetchFn" />
        </template>
      </UModal>`}),play:async({canvasElement:e})=>{let t=S(e.ownerDocument.body);await x.click(await t.findByTestId(`merge-choice-${C[0].field}`).then(e=>S(e).getAllByRole(`radio`)[0])),await x.click(await t.findByTestId(`merge-choice-${C[1].field}`).then(e=>S(e).getAllByRole(`radio`)[0])),await x.click(t.getByRole(`button`,{name:`Apply`})),await b(await t.findByTestId(`stale-version-notice`)).toHaveTextContent(`Changed by someone else meanwhile`),await b(t.getByRole(`button`,{name:`Reload`})).toBeInTheDocument()}},A=[`Conflicts`,`FromTheGoLive`,`SnapshotValue`,`StaleVersion`]})))()}j();export{T as Conflicts,E as FromTheGoLive,O as SnapshotValue,k as StaleVersion,A as __namedExportsOrder,w as default};