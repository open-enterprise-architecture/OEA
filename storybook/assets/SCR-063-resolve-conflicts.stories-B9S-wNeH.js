import{n as e}from"./rolldown-runtime-sJBDdmOt.js";import{a as t,r as n}from"./session-XQCaIn5R.js";import{K as r,q as i}from"./iframe-BaURZLbL.js";import{n as a,t as o}from"./AppHeader-yKzPzPKR.js";import{_ as s,f as c,i as l,m as u,p as d,s as f,u as p}from"./solutions-CcCTJBgO.js";import{n as m,t as h}from"./SolutionPage-DzFGWjqx.js";import{n as g,t as _}from"./DeltaMergeDialog-C7ZGk5FP.js";var v,y,b,x,S,C,w,T,E,D,O;function k(){return(k=e((()=>{i(),a(),g(),m(),n(),u(),{expect:v,userEvent:y,within:b}=__STORYBOOK_MODULE_TEST__,x=[d(p.id),d(p.id,{field:`fd000000-0000-4000-8000-000000000001`,label:`Owner`,dataType:`string`,before:`IT`,current:`Finance`,after:`Sales`})],S={title:`Screens/SCR-063 Resolve conflicts`,component:_},C={render:()=>({components:{AppHeader:o,DeltaMergeDialog:_,UModal:r},setup:()=>(t.me=f,t.loaded=!0,{fetchFn:s({me:f,deltas:[...l,p],goLiveConflicts:x}).fetch,id:c[0].id,conflicts:x}),template:`
      <AppHeader :fetch-fn="fetchFn" />
      <UModal :open="true" title="Resolve conflicts">
        <template #body>
          <DeltaMergeDialog :solution-id="id" :conflicts="conflicts" :fetch-fn="fetchFn" />
        </template>
      </UModal>`}),play:async({canvasElement:e})=>{let t=b(e.ownerDocument.body);await v(await t.findByText(`Keep the current value: 15`)).toBeInTheDocument(),await v(t.getByRole(`button`,{name:`Apply`})).toBeDisabled()}},w={render:()=>({components:{AppHeader:o,SolutionPage:h},setup:()=>(t.me=f,t.loaded=!0,{fetchFn:s({me:f,deltas:[...l,p],goLiveConflicts:x}).fetch,id:c[0].id}),template:`
      <AppHeader :fetch-fn="fetchFn" />
      <SolutionPage :id="id" :fetch-fn="fetchFn" />`}),play:async({canvasElement:e})=>{let t=b(e),n=b(e.ownerDocument.body);await y.click(await t.findByRole(`button`,{name:`Go live`})),await v(await n.findByText(`Resolve conflicts`)).toBeInTheDocument(),await v(n.getByRole(`button`,{name:`Apply`})).toBeDisabled()}},T=d(p.id,{kind:`not-in-metamodel`,field:`fd000000-0000-4000-8000-000000000007`,label:`Cost Center`,dataType:`string`,before:null,current:null,after:`CC-100`}),E={render:()=>({components:{AppHeader:o,DeltaMergeDialog:_,UModal:r},setup:()=>(t.me=f,t.loaded=!0,{fetchFn:s({me:f,deltas:[...l,p],goLiveConflicts:[T]}).fetch,id:c[0].id,conflicts:[T]}),template:`
      <AppHeader :fetch-fn="fetchFn" />
      <UModal :open="true" title="Resolve conflicts">
        <template #body>
          <DeltaMergeDialog :solution-id="id" :conflicts="conflicts" :fetch-fn="fetchFn" />
        </template>
      </UModal>`}),play:async({canvasElement:e})=>{let t=b(e.ownerDocument.body);await v(await t.findByText(`Resolve later as an open issue`)).toBeInTheDocument(),await v(t.getByRole(`button`,{name:`Apply`})).toBeEnabled()}},D={render:()=>({components:{AppHeader:o,DeltaMergeDialog:_,UModal:r},setup:()=>(t.me=f,t.loaded=!0,{fetchFn:s({me:f,deltas:[...l,structuredClone(p)],goLiveConflicts:x,staleOnce:!0}).fetch,id:c[0].id,conflicts:x}),template:`
      <AppHeader :fetch-fn="fetchFn" />
      <UModal :open="true" title="Resolve conflicts">
        <template #body>
          <DeltaMergeDialog :solution-id="id" :conflicts="conflicts" :fetch-fn="fetchFn" />
        </template>
      </UModal>`}),play:async({canvasElement:e})=>{let t=b(e.ownerDocument.body);await y.click(await t.findByTestId(`merge-choice-${x[0].field}`).then(e=>b(e).getAllByRole(`radio`)[0])),await y.click(await t.findByTestId(`merge-choice-${x[1].field}`).then(e=>b(e).getAllByRole(`radio`)[0])),await y.click(t.getByRole(`button`,{name:`Apply`})),await v(await t.findByTestId(`stale-version-notice`)).toHaveTextContent(`Changed by someone else meanwhile`),await v(t.getByRole(`button`,{name:`Reload`})).toBeInTheDocument()}},O=[`Conflicts`,`FromTheGoLive`,`SnapshotValue`,`StaleVersion`]})))()}k();export{C as Conflicts,w as FromTheGoLive,E as SnapshotValue,D as StaleVersion,O as __namedExportsOrder,S as default};