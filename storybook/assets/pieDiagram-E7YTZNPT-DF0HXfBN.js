import{n as e}from"./rolldown-runtime-Dxh6kD9_.js";import{n as t,r as n}from"./mermaid-parser.core-C3p_UeFi.js";import{Ci as r,Gr as i,Hi as a,Ki as o,Kr as s,Si as c,Ti as l,Ui as u,Yr as d,Zr as f,_i as p,ai as m,ar as h,ci as g,di as _,er as v,fi as y,ir as b,li as x,ni as S,qi as C,qr as w,si as T}from"./mermaid.core-DERNVsV4.js";import{i as E,n as D}from"./d3-scale-D3DEZXet.js";import{n as O,t as k}from"./chunk-JWPE2WC7-BnIH7Loq.js";var A,j,M,N,P,F,I,L,R,z,B;function V(){return(V=e((()=>{k(),i(),b(),p(),a(),C(),t(),d(),D(),A=T.pie,j={sections:new Map,showData:!1,config:A},M=j.sections,N=j.showData,P=structuredClone(A),F={getConfig:o(()=>structuredClone(P),`getConfig`),clear:o(()=>{M=new Map,N=j.showData,S()},`clear`),setDiagramTitle:l,getDiagramTitle:y,setAccTitle:r,getAccTitle:x,setAccDescription:c,getAccDescription:g,addSection:o(({label:e,value:t})=>{if(t<0)throw Error(`"${e}" has invalid value: ${t}. Negative values are not allowed in pie charts. All slice values must be >= 0.`);M.has(e)||(M.set(e,t),u.debug(`added new section: ${e}, with value: ${t}`))},`addSection`),getSections:o(()=>M,`getSections`),setShowData:o(e=>{N=e},`setShowData`),getShowData:o(()=>N,`getShowData`)},I=o((e,t)=>{O(e,t),t.setShowData(e.showData),e.sections.map(t.addSection)},`populateDb`),L={parse:o(async e=>{let t=await n(`pie`,e);u.debug(t),I(t,F)},`parse`)},R=o(e=>`
  .pieCircle{
    stroke: ${e.pieStrokeColor};
    stroke-width : ${e.pieStrokeWidth};
    opacity : ${e.pieOpacity};
  }
  .pieCircle.highlighted{
    scale: 1.05;
    opacity: 1;
  }
  .pieCircle.highlightedOnHover:hover{
    transition-duration: 250ms;
    scale: 1.05;
    opacity: 1;
  }
  .pieOuterCircle{
    stroke: ${e.pieOuterStrokeColor};
    stroke-width: ${e.pieOuterStrokeWidth};
    fill: none;
  }
  .pieTitleText {
    text-anchor: middle;
    font-size: ${e.pieTitleTextSize};
    fill: ${e.pieTitleTextColor};
    font-family: ${e.fontFamily};
  }
  .slice {
    font-family: ${e.fontFamily};
    fill: ${e.pieSectionTextColor};
    font-size:${e.pieSectionTextSize};
    // fill: white;
  }
  .legend text {
    fill: ${e.pieLegendTextColor};
    font-family: ${e.fontFamily};
    font-size: ${e.pieLegendTextSize};
  }
`,`getStyles`),z=o(e=>{let t=[...e.values()].reduce((e,t)=>e+t,0),n=[...e.entries()].map(([e,t])=>({label:e,value:t})).filter(e=>e.value/t*100>=1);return f().value(e=>e.value).sort(null)(n)},`createPieArcs`),B={parser:L,db:F,renderer:{draw:o((e,t,n,r)=>{u.debug(`rendering pie chart
`+e);let i=r.db,a=_(),o=v(i.getConfig(),a.pie),c=s(t),l=c.append(`g`);l.attr(`transform`,`translate(225,225)`);let{themeVariables:d}=a,[f]=h(d.pieOuterStrokeWidth);f??=2;let p=o.legendPosition,g=o.textPosition,y=o.donutHole>0&&o.donutHole<=.9?o.donutHole:0,b=w().innerRadius(y*185).outerRadius(185),x=w().innerRadius(185*g).outerRadius(185*g),S=l.append(`g`);S.append(`circle`).attr(`cx`,0).attr(`cy`,0).attr(`r`,185+f/2).attr(`class`,`pieOuterCircle`);let C=i.getSections(),T=z(C),D=[d.pie1,d.pie2,d.pie3,d.pie4,d.pie5,d.pie6,d.pie7,d.pie8,d.pie9,d.pie10,d.pie11,d.pie12],O=0;C.forEach(e=>{O+=e});let k=T.filter(e=>(e.data.value/O*100).toFixed(0)!==`0`),A=E(D).domain([...C.keys()]);S.selectAll(`mySlices`).data(k).enter().append(`path`).attr(`d`,b).attr(`fill`,e=>A(e.data.label)).attr(`class`,e=>{let t=`pieCircle`;return o.highlightSlice===`hover`?t+=` highlightedOnHover`:o.highlightSlice===e.data.label&&(t+=` highlighted`),t}),S.selectAll(`mySlices`).data(k).enter().append(`text`).text(e=>(e.data.value/O*100).toFixed(0)+`%`).attr(`transform`,e=>`translate(`+x.centroid(e)+`)`).style(`text-anchor`,`middle`).attr(`class`,`slice`);let j=l.append(`text`).text(i.getDiagramTitle()).attr(`x`,0).attr(`y`,-200).attr(`class`,`pieTitleText`),M=[...C.entries()].map(([e,t])=>({label:e,value:t})),N=l.selectAll(`.legend`).data(M).enter().append(`g`).attr(`class`,`legend`);N.append(`rect`).attr(`width`,18).attr(`height`,18).style(`fill`,e=>A(e.label)).style(`stroke`,e=>A(e.label)),N.append(`text`).attr(`x`,22).attr(`y`,14).text(e=>i.getShowData()?`${e.label} [${e.value}]`:e.label);let P=Math.max(...N.selectAll(`text`).nodes().map(e=>e?.getBoundingClientRect().width??0)),F=450,I=490,L=M.length*22;switch(p){case`center`:N.attr(`transform`,(e,t)=>{let n=22*M.length/2,r=-P/2-22,i=t*22-n;return`translate(`+r+`,`+i+`)`});break;case`top`:F+=L,N.attr(`transform`,(e,t)=>`translate(${-P/2-22}, ${t*22-185})`),S.attr(`transform`,()=>`translate(0, ${L+22})`);break;case`bottom`:F+=L,N.attr(`transform`,(e,t)=>{let n=-P/2-22,r=t*22- -207;return`translate(`+n+`,`+r+`)`});break;case`left`:I+=22+P,N.attr(`transform`,(e,t)=>{let n=22*M.length/2;return`translate(-207,`+(t*22-n)+`)`}),S.attr(`transform`,()=>`translate(${P+18+4}, 0)`);break;default:I+=22+P,N.attr(`transform`,(e,t)=>{let n=22*M.length/2;return`translate(216,`+(t*22-n)+`)`})}let R=j.node()?.getBoundingClientRect().width??0,B=225-R/2,V=225+R/2,H=Math.min(0,B),U=Math.max(I,V)-H;c.attr(`viewBox`,`${H} 0 ${U} ${F}`),m(c,F,U,o.useMaxWidth)},`draw`)},styles:R}})))()}V();export{B as diagram};